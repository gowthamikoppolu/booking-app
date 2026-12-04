# Seat booking: React + Spring Boot + MySQL

Limited-capacity events (concerts, buses, workshops). Users place short holds, confirm them into bookings, and the system never sells more seats than exist.

```
booking-app/
├── backend/    Spring Boot 3 (Java 21) REST API, JPA, MySQL
├── frontend/   React 18 + Vite
└── docker-compose.yml   local MySQL
```

## Run it locally

You need Java 21, Maven, Node 20+ and Docker (for MySQL).

```bash
# 1. Database
docker compose up -d db

# 2. Backend (http://localhost:8080)
cd backend
mvn spring-boot:run

# 3. Frontend (http://localhost:5173), in a second terminal
cd frontend
npm install
npm run dev
```

The Vite dev server proxies `/api` to port 8080, so no CORS setup is needed locally.

## Run the tests

```bash
cd backend
mvn test
```

The tests use in-memory H2 in MySQL mode, with real transactions and real row locks. They include concurrency tests: 40 threads race for 10 seats, and 10 threads retry the same confirm at once.

## API

Signed-in routes take `Authorization: Bearer <token>`.

| Method | Path | Who | Purpose |
|---|---|---|---|
| POST | `/api/auth/signup` | anyone | `{email, password, role: "user"\|"organiser"}` |
| POST | `/api/auth/login` | anyone | returns `{token}` |
| GET | `/api/auth/me` | signed in | current user |
| POST | `/api/events` | organiser | `{name, capacity}` |
| GET | `/api/events` | signed in | every event with live availability |
| GET | `/api/events/{id}` | signed in | one event |
| POST | `/api/events/{id}/holds` | signed in | `{seats}` (1 to 10); hold lasts 120 s |
| POST | `/api/reservations/{id}/confirm` | owner | requires `Idempotency-Key` header |
| POST | `/api/reservations/{id}/cancel` | owner | cancels a hold or booking |
| GET | `/api/me/reservations` | signed in | your own holds and bookings |

Errors: `{"error": "sold_out", "message": "Only 2 seat(s) left"}`. Codes: 401 not logged in, 403 not allowed, 404 not found (also used for someone else's reservation), 409 sold out or invalid state, 410 hold expired, 422 idempotency key reused for a different request.

## How each guarantee is enforced

| Guarantee | Mechanism | Where |
|---|---|---|
| **G1** No oversell | Lock the event row (`SELECT ... FOR UPDATE`), then `UPDATE events SET reserved = reserved + n WHERE id = ? AND reserved + n <= capacity`. The database decides whether the seats fit. A `CHECK (reserved <= capacity)` backs it up. | `ReservationService.hold`, `EventRepository.reserveSeats` |
| **G2** Holds release | Each hold request releases expired holds under the same lock before it checks. A sweeper runs every 5 s for idle events. Availability reads ignore expired holds. | `ExpiryService`, `ReservationRepository.lockExpired` |
| **G3** Idempotent confirm | The idempotency row is inserted in the same transaction as the booking. A `UNIQUE (user_id, idem_key)` index lets one request win. The loser rolls back and returns the winner's stored response. | `ReservationService.confirm`, `IdempotencyKey` |
| **G4** Owners only | Every confirm and cancel compares the reservation's `userId` with the caller, on the server. Someone else's id returns 404, the same as a missing one. | `ReservationService.doConfirm`, `cancel` |
| **G5** Books reconcile | `events.reserved` changes only in the same transaction as the reservation row it accounts for. `GET /events/{id}` returns `reconciled`, and the tests recompute the books from raw rows. | `EventService.view`, `BookingRulesTest.assertBalanced` |

### Lock order

Every transaction takes locks in this order: **event row first, then reservation rows**. The expiry sweeper and cancel both follow it, which prevents deadlocks.

### Why a transaction can be rolled back safely

Expired holds are released before the availability check, inside the same transaction. If the check then fails and the transaction rolls back, the release is undone too. The answer is still correct, because the check ran after the release. The sweeper releases those holds on its next pass.

## Deploy

You need three things hosted: MySQL, the backend, and the frontend.

1. **MySQL.** Use a managed MySQL (PlanetScale, Aiven, Railway, or a cloud provider). Create a database called `booking` and a user. Note the host, user and password.
2. **Backend.** Deploy `backend/` as a Docker service (Render, Railway, Fly.io). Set these environment variables:
   - `DB_URL` = `jdbc:mysql://HOST:3306/booking` (add `?sslMode=REQUIRED` if your provider needs TLS)
   - `DB_USER`, `DB_PASSWORD`
   - `CORS_ORIGINS` = your frontend's URL, for example `https://your-app.netlify.app`
   - `PORT` is usually set by the host. Check `GET /api/events` returns 401 (it means the server is up).
3. **Frontend.** Deploy `frontend/` as a static site (Netlify, Vercel, Render static). Set the build variable `VITE_API_BASE` = `https://YOUR-BACKEND-URL/api`, then run `npm run build` and publish `dist/`. Add a rewrite rule so every path serves `index.html`, which React Router needs.

## Known limits

- **Schema:** `ddl-auto=update` creates tables from the entities. A real project would add Flyway migrations.
- **Organisers:** anyone can sign up as an organiser. Production would need an admin to grant the role.
- **Holds have no idempotency key.** A retried hold request can create a second hold. Only confirm is required to be idempotent. Adding a key to holds is the next step.
- **Single-node assumptions:** the sweeper runs on every instance. That is safe, because each release is done under the event lock, but it does repeated work when you scale out.
