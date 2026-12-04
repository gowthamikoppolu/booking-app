import { useState } from "react";
import { api } from "../api.js";

export default function CreateEvent({ session }) {
  const [name, setName] = useState("");
  const [capacity, setCapacity] = useState(50);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  async function submit(e) {
    e.preventDefault();
    setMessage("");
    setError("");
    try {
      const ev = await api("/events", {
        method: "POST",
        token: session.token,
        body: { name, capacity: Number(capacity) },
      });
      setMessage(`Created "${ev.name}" with ${ev.capacity} seats.`);
      setName("");
    } catch (err) {
      setError(err.message);
    }
  }

  return (
    <section>
      <h1>Create event</h1>
      <form className="stack" onSubmit={submit}>
        <label>
          Name
          <input value={name} onChange={(e) => setName(e.target.value)} maxLength={120} required />
        </label>
        <label>
          Seats
          <input
            type="number"
            min={1}
            max={100000}
            value={capacity}
            onChange={(e) => setCapacity(e.target.value)}
            required
          />
        </label>
        <button type="submit">Create</button>
      </form>
      {message && <p className="notice">{message}</p>}
      {error && <p className="error">{error}</p>}
    </section>
  );
}
