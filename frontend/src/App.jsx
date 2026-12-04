import { useState } from "react";
import { Link, Navigate, Route, Routes, useNavigate } from "react-router-dom";
import Login from "./pages/Login.jsx";
import Events from "./pages/Events.jsx";
import MyBookings from "./pages/MyBookings.jsx";
import CreateEvent from "./pages/CreateEvent.jsx";
import { clearSession, loadSession, saveSession } from "./session.js";

export default function App() {
  const [session, setSession] = useState(loadSession);
  const navigate = useNavigate();

  function handleLogin(next) {
    saveSession(next);
    setSession(next);
    navigate("/");
  }

  function logout() {
    clearSession();
    setSession(null);
    navigate("/");
  }

  if (!session) {
    return <Login onLogin={handleLogin} />;
  }

  return (
    <>
      <header className="topbar">
        <strong>Seat Booking</strong>
        <nav>
          <Link to="/">Events</Link>
          <Link to="/bookings">My bookings</Link>
          {session.role === "organiser" && <Link to="/organiser">Create event</Link>}
        </nav>
        <span className="who">
          {session.email} <button onClick={logout}>Log out</button>
        </span>
      </header>
      <main>
        <Routes>
          <Route path="/" element={<Events session={session} />} />
          <Route path="/bookings" element={<MyBookings session={session} />} />
          <Route
            path="/organiser"
            element={
              session.role === "organiser" ? (
                <CreateEvent session={session} />
              ) : (
                <p className="error">Only organisers can create events.</p>
              )
            }
          />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
    </>
  );
}
