package com.example.booking.dto;

/** Request and response shapes. Records give us immutable data with no boilerplate. */
public final class Dtos {

    private Dtos() {
    }

    public record SignupRequest(String email, String password, String role) {
    }

    public record LoginRequest(String email, String password) {
    }

    public record CreateEventRequest(String name, Integer capacity) {
    }

    public record HoldRequest(Integer seats) {
    }

    public record UserView(long id, String email, String role) {
    }

    /** available = capacity - activeHoldSeats - confirmedSeats. reconciled is true when the stored counter agrees. */
    public record EventView(long id, String name, int capacity, long available,
                            long activeHoldSeats, long confirmedSeats, boolean reconciled) {
    }

    /** expiresAt and secondsLeft are set only for holds. */
    public record ReservationView(long id, long eventId, String eventName, int seats, String status,
                                  String expiresAt, Long secondsLeft, String createdAt) {
    }

    /** A stored confirm response, replayed verbatim to retries. */
    public record StoredResponse(int status, String body) {
    }
}
