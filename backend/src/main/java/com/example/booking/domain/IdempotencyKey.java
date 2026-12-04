package com.example.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * Remembers the answer to a confirm request, keyed by (user, Idempotency-Key).
 * The unique constraint lets exactly one request with a given key claim it (G3).
 */
@Entity
@Table(name = "idempotency_keys",
        uniqueConstraints = @UniqueConstraint(name = "uk_idem_user_key", columnNames = {"user_id", "idem_key"}))
public class IdempotencyKey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "idem_key", nullable = false, length = 128)
    private String idemKey;

    /** What the request was for, e.g. "confirm:42". A reused key with a different fingerprint is refused. */
    @Column(nullable = false, length = 128)
    private String fingerprint;

    private int statusCode;

    @Column(length = 2000)
    private String responseJson;

    @Column(nullable = false)
    private Instant createdAt;

    protected IdempotencyKey() {
        // required by JPA
    }

    public IdempotencyKey(long userId, String idemKey, String fingerprint, Instant createdAt) {
        this.userId = userId;
        this.idemKey = idemKey;
        this.fingerprint = fingerprint;
        this.createdAt = createdAt;
    }

    /** Stores the response to replay. Called in the same transaction as the booking it describes. */
    public void complete(int statusCode, String responseJson) {
        this.statusCode = statusCode;
        this.responseJson = responseJson;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public String getResponseJson() {
        return responseJson;
    }
}
