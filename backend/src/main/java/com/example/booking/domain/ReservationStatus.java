package com.example.booking.domain;

public enum ReservationStatus {
    HELD,      // seats are taken until expiresAt
    CONFIRMED, // a booking; seats are taken until cancelled
    CANCELLED, // seats returned by the user
    EXPIRED    // seats returned because the hold's TTL passed
}
