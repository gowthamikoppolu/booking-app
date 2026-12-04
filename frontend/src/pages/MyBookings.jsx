import { useCallback, useEffect, useState } from "react";
import { api, idemKeyFor } from "../api.js";

export default function MyBookings({ session }) {
  const [items, setItems] = useState([]);
  const [error, setError] = useState("");
  const [now, setNow] = useState(Date.now());

  const load = useCallback(async () => {
    try {
      const data = await api("/me/reservations", { token: session.token });
      // Remember when the server answered. The countdown runs from that moment, so we never parse dates.
      const received = Date.now();
      setItems(data.reservations.map((r) => ({ ...r, receivedAt: received })));
      setError("");
    } catch (err) {
      setError(err.message);
    }
  }, [session.token]);

  useEffect(() => {
    load();
    const poll = setInterval(load, 3000);
    const tick = setInterval(() => setNow(Date.now()), 1000);
    return () => {
      clearInterval(poll);
      clearInterval(tick);
    };
  }, [load]);

  async function confirm(r) {
    setError("");
    try {
      await api(`/reservations/${r.id}/confirm`, {
        method: "POST",
        token: session.token,
        idemKey: idemKeyFor(r.id),
      });
    } catch (err) {
      setError(err.message);
    }
    load();
  }

  async function cancel(r) {
    setError("");
    try {
      await api(`/reservations/${r.id}/cancel`, { method: "POST", token: session.token });
    } catch (err) {
      setError(err.message);
    }
    load();
  }

  return (
    <section>
      <h1>My bookings</h1>
      {error && <p className="error">{error}</p>}
      {items.length === 0 && <p>You have no holds or bookings.</p>}
      <ul className="list">
        {items.map((r) => {
          const remaining =
            r.secondsLeft == null ? null : Math.max(0, r.secondsLeft - Math.floor((now - r.receivedAt) / 1000));
          const holdLive = r.status === "held" && remaining > 0;
          const status = r.status === "held" && !holdLive ? "expired" : r.status;
          return (
            <li key={r.id} className="card">
              <h2>{r.eventName}</h2>
              <p>
                {r.seats} seat(s) · <span className={`status ${status}`}>{status}</span>
                {holdLive && <> · {remaining}s left to confirm</>}
              </p>
              <div className="row">
                {holdLive && <button onClick={() => confirm(r)}>Confirm booking</button>}
                {(holdLive || r.status === "confirmed") && (
                  <button className="secondary" onClick={() => cancel(r)}>
                    {r.status === "held" ? "Release hold" : "Cancel booking"}
                  </button>
                )}
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
