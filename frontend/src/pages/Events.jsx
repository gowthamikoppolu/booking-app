import { useCallback, useEffect, useState } from "react";
import { api } from "../api.js";

const MAX_SEATS_PER_HOLD = 10;

export default function Events({ session }) {
  const [events, setEvents] = useState([]);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const load = useCallback(async () => {
    try {
      const data = await api("/events", { token: session.token });
      setEvents(data.events);
      setError("");
    } catch (err) {
      setError(err.message);
    }
  }, [session.token]);

  // Refresh every 3 seconds so availability stays live.
  useEffect(() => {
    load();
    const timer = setInterval(load, 3000);
    return () => clearInterval(timer);
  }, [load]);

  async function hold(eventId, seats) {
    setError("");
    setNotice("");
    try {
      const r = await api(`/events/${eventId}/holds`, {
        method: "POST",
        token: session.token,
        body: { seats },
      });
      setNotice(`Held ${r.seats} seat(s). Confirm within ${r.secondsLeft} seconds in My bookings.`);
      load();
    } catch (err) {
      setError(err.message);
      load();
    }
  }

  return (
    <section>
      <h1>Events</h1>
      {error && <p className="error">{error}</p>}
      {notice && <p className="notice">{notice}</p>}
      {events.length === 0 && !error && <p>No events yet.</p>}
      <div className="grid">
        {events.map((ev) => (
          <EventCard key={ev.id} event={ev} onHold={hold} />
        ))}
      </div>
    </section>
  );
}

function EventCard({ event, onHold }) {
  const maxSeats = Math.min(MAX_SEATS_PER_HOLD, event.available);
  const [seats, setSeats] = useState(1);
  const soldOut = event.available === 0;

  return (
    <article className="card">
      <h2>{event.name}</h2>
      <p>
        <strong>{event.available}</strong> of {event.capacity} seats free
      </p>
      {!event.reconciled && <p className="error">Counts are being corrected. Refresh in a moment.</p>}
      <div className="row">
        <select
          value={Math.min(seats, Math.max(1, maxSeats))}
          onChange={(e) => setSeats(Number(e.target.value))}
          disabled={soldOut}
          aria-label="Seats"
        >
          {Array.from({ length: Math.max(1, maxSeats) }, (_, i) => i + 1).map((n) => (
            <option key={n} value={n}>
              {n}
            </option>
          ))}
        </select>
        <button onClick={() => onHold(event.id, Math.min(seats, maxSeats))} disabled={soldOut}>
          {soldOut ? "Sold out" : "Hold seats"}
        </button>
      </div>
    </article>
  );
}
