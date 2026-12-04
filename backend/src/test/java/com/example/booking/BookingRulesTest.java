package com.example.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.booking.common.ApiException;
import com.example.booking.domain.Event;
import com.example.booking.domain.Reservation;
import com.example.booking.domain.ReservationStatus;
import com.example.booking.domain.User;
import com.example.booking.dto.Dtos.EventView;
import com.example.booking.dto.Dtos.ReservationView;
import com.example.booking.dto.Dtos.StoredResponse;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.ReservationRepository;
import com.example.booking.service.AuthService;
import com.example.booking.service.EventService;
import com.example.booking.service.ReservationService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Tests for guarantees G1 to G5. Runs on in-memory H2 in MySQL mode with real transactions and locks. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:rules;MODE=MySQL;LOCK_TIMEOUT=10000;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.hold-ttl-seconds=120"
})
class BookingRulesTest {

    @Autowired AuthService auth;
    @Autowired EventService events;
    @Autowired ReservationService reservations;
    @Autowired EventRepository eventRepo;
    @Autowired ReservationRepository reservationRepo;

    private ExecutorService pool;

    @AfterEach
    void stopPool() {
        if (pool != null) pool.shutdownNow();
    }

    // ---------- helpers

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    private User user() {
        return auth.signup(unique("user"), "password123", "user");
    }

    private User organiser() {
        return auth.signup(unique("org"), "password123", "organiser");
    }

    private long event(User org, int capacity) {
        return events.create(org, "Gig", capacity).id();
    }

    /** Recomputes the books from raw rows, not from the view code, and checks G1 and G5. */
    private void assertBalanced(long eventId, int capacity, long expectedAvailable) {
        Instant now = Instant.now();
        Event ev = eventRepo.findById(eventId).orElseThrow();
        long active = 0;
        long confirmed = 0;
        long expiredHeld = 0;
        for (Reservation r : reservationRepo.findAll()) {
            if (r.getEventId() != eventId) continue;
            switch (r.getStatus()) {
                case HELD -> {
                    if (r.getExpiresAt().isAfter(now)) active += r.getSeats();
                    else expiredHeld += r.getSeats();
                }
                case CONFIRMED -> confirmed += r.getSeats();
                default -> { }
            }
        }
        assertTrue(active + confirmed <= capacity, "G1 broken: oversold");
        assertEquals(active + confirmed + expiredHeld, ev.getReserved(), "G5 broken: counter does not match rows");
        assertEquals(expectedAvailable, capacity - active - confirmed);
    }

    // ---------- accounts and roles

    @Test
    void wrongPasswordIsRefusedAndOnlyOrganisersCanCreateEvents() {
        User u = user();
        assertThrows(ApiException.class, () -> auth.login(u.getEmail(), "wrong-password"));
        ApiException e = assertThrows(ApiException.class, () -> events.create(u, "Gig", 5));
        assertEquals(403, e.status());
    }

    // ---------- G1: no oversell

    @Test
    void G1_last_seats_are_sold_once_under_concurrency() throws Exception {
        User org = organiser();
        long ev = event(org, 10);
        List<User> users = new ArrayList<>();
        for (int i = 0; i < 40; i++) users.add(user());

        pool = Executors.newFixedThreadPool(users.size());
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (User u : users) {
            results.add(pool.submit(attempt(u.getId(), ev, 1, go)));
        }
        go.countDown(); // release all requests at once

        int succeeded = 0;
        int soldOut = 0;
        for (Future<Integer> f : results) {
            int code = f.get(60, TimeUnit.SECONDS);
            if (code == 201) succeeded++;
            else if (code == 409) soldOut++;
            else throw new AssertionError("unexpected status " + code);
        }
        assertEquals(10, succeeded);
        assertEquals(30, soldOut);
        assertBalanced(ev, 10, 0);
    }

    @Test
    void G1_mixed_hold_sizes_never_exceed_capacity() throws Exception {
        User org = organiser();
        long ev = event(org, 10);
        List<User> users = new ArrayList<>();
        for (int i = 0; i < 7; i++) users.add(user());

        pool = Executors.newFixedThreadPool(users.size());
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (User u : users) {
            results.add(pool.submit(attempt(u.getId(), ev, 3, go)));
        }
        go.countDown();

        int succeeded = 0;
        for (Future<Integer> f : results) {
            if (f.get(60, TimeUnit.SECONDS) == 201) succeeded++;
        }
        assertEquals(3, succeeded); // 9 of 10 seats; a fourth hold of 3 does not fit
        assertBalanced(ev, 10, 1);
    }

    /** Waits on the latch, then tries one hold and returns the HTTP-style status. */
    private Callable<Integer> attempt(long userId, long eventId, int seats, CountDownLatch go) {
        return () -> {
            go.await();
            try {
                reservations.hold(userId, eventId, seats);
                return 201;
            } catch (ApiException e) {
                return e.status();
            }
        };
    }

    // ---------- G3: idempotent confirm

    @Test
    void G3_retry_with_same_key_returns_the_same_booking() {
        User org = organiser();
        long ev = event(org, 5);
        User u = user();
        ReservationView hold = reservations.hold(u.getId(), ev, 2);

        StoredResponse first = reservations.confirm(u.getId(), hold.id(), "key-1");
        StoredResponse second = reservations.confirm(u.getId(), hold.id(), "key-1");

        assertEquals(200, first.status());
        assertEquals(first.body(), second.body()); // byte-for-byte identical
        assertBalanced(ev, 5, 3);
    }

    @Test
    void G3_concurrent_retries_with_same_key_all_get_the_same_answer() throws Exception {
        User org = organiser();
        long ev = event(org, 5);
        User u = user();
        ReservationView hold = reservations.hold(u.getId(), ev, 1);

        pool = Executors.newFixedThreadPool(10);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<StoredResponse>> results = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            results.add(pool.submit(() -> {
                go.await();
                return reservations.confirm(u.getId(), hold.id(), "same-key");
            }));
        }
        go.countDown();

        String firstBody = null;
        for (Future<StoredResponse> f : results) {
            StoredResponse r = f.get(60, TimeUnit.SECONDS);
            assertEquals(200, r.status());
            if (firstBody == null) firstBody = r.body();
            assertEquals(firstBody, r.body());
        }
        assertBalanced(ev, 5, 4);
    }

    @Test
    void G3_reusing_a_key_for_a_different_hold_is_refused() {
        User org = organiser();
        long ev = event(org, 5);
        User u = user();
        ReservationView r1 = reservations.hold(u.getId(), ev, 1);
        ReservationView r2 = reservations.hold(u.getId(), ev, 1);

        reservations.confirm(u.getId(), r1.id(), "shared");
        ApiException e = assertThrows(ApiException.class,
                () -> reservations.confirm(u.getId(), r2.id(), "shared"));
        assertEquals(422, e.status());
    }

    @Test
    void confirm_without_an_idempotency_key_is_refused() {
        User org = organiser();
        long ev = event(org, 5);
        User u = user();
        ReservationView hold = reservations.hold(u.getId(), ev, 1);
        ApiException e = assertThrows(ApiException.class, () -> reservations.confirm(u.getId(), hold.id(), null));
        assertEquals(400, e.status());
    }

    // ---------- G4: owners only

    @Test
    void G4_only_the_owner_can_confirm_or_cancel() {
        User org = organiser();
        long ev = event(org, 5);
        User owner = user();
        User stranger = user();
        ReservationView hold = reservations.hold(owner.getId(), ev, 2);

        ApiException confirm = assertThrows(ApiException.class,
                () -> reservations.confirm(stranger.getId(), hold.id(), "x"));
        assertEquals(404, confirm.status());

        ApiException cancel = assertThrows(ApiException.class,
                () -> reservations.cancel(stranger.getId(), hold.id()));
        assertEquals(404, cancel.status());

        assertTrue(reservations.mine(stranger.getId()).isEmpty());
        assertEquals(200, reservations.confirm(owner.getId(), hold.id(), "x").status());
    }

    // ---------- cancel and G5

    @Test
    void cancel_returns_seats_and_cannot_be_repeated() {
        User org = organiser();
        long ev = event(org, 3);
        User u = user();
        ReservationView hold = reservations.hold(u.getId(), ev, 3);

        ReservationView cancelled = reservations.cancel(u.getId(), hold.id());
        assertEquals("cancelled", cancelled.status());
        assertBalanced(ev, 3, 3);

        ApiException e = assertThrows(ApiException.class, () -> reservations.cancel(u.getId(), hold.id()));
        assertEquals(409, e.status());
    }

    @Test
    void G5_books_reconcile_after_mixed_activity() {
        User org = organiser();
        long ev = event(org, 10);
        User a = user();
        User b = user();
        User c = user();
        ReservationView ra = reservations.hold(a.getId(), ev, 2);
        ReservationView rb = reservations.hold(b.getId(), ev, 3);
        reservations.confirm(a.getId(), ra.id(), "a-1");
        reservations.cancel(b.getId(), rb.id());
        reservations.hold(c.getId(), ev, 4);

        assertBalanced(ev, 10, 4); // 2 confirmed + 4 held = 6 taken
        assertTrue(events.get(ev).reconciled());
        EventView view = events.get(ev);
        assertEquals(4, view.available());
    }
}
