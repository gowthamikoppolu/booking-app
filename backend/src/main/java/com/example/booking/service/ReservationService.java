package com.example.booking.service;

import com.example.booking.common.ApiException;
import com.example.booking.domain.Event;
import com.example.booking.domain.IdempotencyKey;
import com.example.booking.domain.Reservation;
import com.example.booking.domain.ReservationStatus;
import com.example.booking.dto.Dtos.ReservationView;
import com.example.booking.dto.Dtos.StoredResponse;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.IdempotencyKeyRepository;
import com.example.booking.repository.ReservationRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Holds, confirms and cancels.
 *
 * Lock order is always: event row first, then reservation rows. Following one order everywhere
 * prevents deadlocks between a cancel and the expiry job.
 */
@Service
public class ReservationService {

    private final EventRepository events;
    private final ReservationRepository reservations;
    private final IdempotencyKeyRepository keys;
    private final ExpiryService expiry;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final Duration holdTtl;
    private final int maxSeatsPerHold;

    public ReservationService(EventRepository events, ReservationRepository reservations,
                              IdempotencyKeyRepository keys, ExpiryService expiry, ObjectMapper json,
                              PlatformTransactionManager txManager,
                              @Value("${app.hold-ttl-seconds}") long holdTtlSeconds,
                              @Value("${app.max-seats-per-hold}") int maxSeatsPerHold) {
        this.events = events;
        this.reservations = reservations;
        this.keys = keys;
        this.expiry = expiry;
        this.json = json;
        this.tx = new TransactionTemplate(txManager);
        this.holdTtl = Duration.ofSeconds(holdTtlSeconds);
        this.maxSeatsPerHold = maxSeatsPerHold;
    }

    /**
     * Places a hold on {@code requestedSeats} seats (G1).
     * Steps: lock the event, release expired holds, then try the guarded UPDATE.
     */
    public ReservationView hold(long userId, long eventId, Integer requestedSeats) {
        int seats = requestedSeats == null ? 1 : requestedSeats;
        if (seats < 1 || seats > maxSeatsPerHold) {
            throw new ApiException(400, "invalid_seats", "seats must be a whole number from 1 to " + maxSeatsPerHold);
        }
        return tx.execute(status -> {
            Instant now = Instant.now();
            // Lock the event row. From here until commit, nobody else can change this event's seats.
            Event event = events.findByIdForUpdate(eventId)
                    .orElseThrow(() -> new ApiException(404, "event_not_found", "No such event"));
            expiry.releaseExpiredLocked(eventId, now);
            // The guarded UPDATE is the real check. It changes nothing unless the seats fit.
            if (events.reserveSeats(eventId, seats) != 1) {
                int left = events.remainingSeats(eventId);
                throw new ApiException(409, "sold_out", "Only " + left + " seat(s) left");
            }
            Reservation hold = reservations.save(
                    new Reservation(eventId, userId, seats, now, now.plus(holdTtl)));
            return toView(hold, event.getName(), now);
        });
    }

    /**
     * Turns a hold into a booking (G3, G4).
     *
     * Retries are safe. The idempotency row and the booking change commit together. If two requests
     * race with the same key, the unique index lets only one commit. The loser's transaction rolls back,
     * and it returns the winner's stored response.
     */
    public StoredResponse confirm(long userId, long reservationId, String idemKey) {
        if (idemKey == null || idemKey.isBlank() || idemKey.length() > 128) {
            throw new ApiException(400, "idempotency_key_required",
                    "Send an Idempotency-Key header (1 to 128 characters)");
        }
        String fingerprint = "confirm:" + reservationId;
        try {
            return tx.execute(status -> doConfirm(userId, reservationId, idemKey, fingerprint));
        } catch (DataIntegrityViolationException duplicate) {
            // Another request with this key committed first. Return what it stored.
            Optional<StoredResponse> stored = tx.execute(status -> replay(userId, idemKey, fingerprint));
            return stored.orElseThrow(() -> duplicate);
        }
    }

    private StoredResponse doConfirm(long userId, long reservationId, String idemKey, String fingerprint) {
        Instant now = Instant.now();
        // 1. Lock the reservation row. Concurrent confirms of the same reservation queue here.
        Reservation r = reservations.findByIdForUpdate(reservationId).orElseThrow(ReservationService::notFound);
        // 2. Owner check (G4). A missing reservation and someone else's look identical, so ids cannot be probed.
        if (!r.getUserId().equals(userId)) {
            throw notFound();
        }
        // 3. Claim the idempotency key. A duplicate here throws, which the caller turns into a replay.
        IdempotencyKey claim = keys.saveAndFlush(new IdempotencyKey(userId, idemKey, fingerprint, now));
        // 4. Only now look at the state.
        if (r.getStatus() == ReservationStatus.HELD) {
            if (!r.getExpiresAt().isAfter(now)) {
                throw new ApiException(410, "hold_expired", "This hold has expired. Start a new hold.");
            }
            r.setStatus(ReservationStatus.CONFIRMED);
            r.setExpiresAt(null);
            r.setUpdatedAt(now);
        } else if (r.getStatus() != ReservationStatus.CONFIRMED) {
            throw new ApiException(409, "not_confirmable",
                    "Reservation is " + r.getStatus().name().toLowerCase(Locale.ROOT));
        }
        // If already CONFIRMED, return the existing booking. Never create a second one.
        String body = toJson(toView(r, eventName(r.getEventId()), now));
        claim.complete(200, body);
        return new StoredResponse(200, body);
    }

    private Optional<StoredResponse> replay(long userId, String idemKey, String fingerprint) {
        return keys.findByUserIdAndIdemKey(userId, idemKey).map(k -> {
            if (!k.getFingerprint().equals(fingerprint)) {
                throw new ApiException(422, "idempotency_key_reused",
                        "This Idempotency-Key was already used for a different request");
            }
            return new StoredResponse(k.getStatusCode(), k.getResponseJson());
        });
    }

    /** Cancels a hold or booking and returns its seats (G2, G4, G5). */
    public ReservationView cancel(long userId, long reservationId) {
        return tx.execute(status -> {
            Instant now = Instant.now();
            Long eventId = reservations.findEventIdById(reservationId).orElseThrow(ReservationService::notFound);
            // Event lock first, reservation lock second, the same order as the expiry job.
            Event event = events.findByIdForUpdate(eventId).orElseThrow(ReservationService::notFound);
            Reservation r = reservations.findByIdForUpdate(reservationId).orElseThrow(ReservationService::notFound);
            if (!r.getUserId().equals(userId)) {
                throw notFound();
            }
            if (r.getStatus() != ReservationStatus.HELD && r.getStatus() != ReservationStatus.CONFIRMED) {
                throw new ApiException(409, "not_cancellable",
                        "Reservation is " + r.getStatus().name().toLowerCase(Locale.ROOT));
            }
            r.setStatus(ReservationStatus.CANCELLED);
            r.setExpiresAt(null);
            r.setUpdatedAt(now);
            // Its seats were counted in events.reserved while HELD or CONFIRMED, so return them.
            events.releaseSeats(eventId, r.getSeats());
            return toView(r, event.getName(), now);
        });
    }

    @Transactional(readOnly = true)
    public List<ReservationView> mine(long userId) {
        Instant now = Instant.now();
        return reservations.findByUserIdOrderByIdDesc(userId).stream()
                .map(r -> toView(r, eventName(r.getEventId()), now))
                .toList();
    }

    private String eventName(long eventId) {
        return events.findById(eventId).map(Event::getName).orElse("");
    }

    private ReservationView toView(Reservation r, String eventName, Instant now) {
        String status = r.getStatus().name().toLowerCase(Locale.ROOT);
        Long secondsLeft = null;
        if (r.getStatus() == ReservationStatus.HELD) {
            if (r.getExpiresAt().isAfter(now)) {
                secondsLeft = Duration.between(now, r.getExpiresAt()).toSeconds();
            } else {
                status = "expired"; // show the truth even if the sweeper has not written it yet
            }
        }
        return new ReservationView(r.getId(), r.getEventId(), eventName, r.getSeats(), status,
                r.getExpiresAt() == null ? null : r.getExpiresAt().toString(),
                secondsLeft, r.getCreatedAt().toString());
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException notFound() {
        return new ApiException(404, "not_found", "No such reservation");
    }
}
