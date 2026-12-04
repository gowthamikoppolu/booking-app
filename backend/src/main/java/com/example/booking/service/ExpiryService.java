package com.example.booking.service;

import com.example.booking.domain.Reservation;
import com.example.booking.domain.ReservationStatus;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.ReservationRepository;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gives back the seats of holds whose TTL has passed (G2).
 *
 * Two triggers call the same logic: every hold request does it inline (so a sold-out answer is
 * never wrong because of stale holds), and a background sweeper does it for idle events.
 */
@Service
public class ExpiryService {

    private static final Logger log = LoggerFactory.getLogger(ExpiryService.class);

    private final EventRepository events;
    private final ReservationRepository reservations;
    private final TransactionTemplate tx;

    public ExpiryService(EventRepository events, ReservationRepository reservations,
                         PlatformTransactionManager txManager) {
        this.events = events;
        this.reservations = reservations;
        this.tx = new TransactionTemplate(txManager);
    }

    /**
     * Must be called inside a transaction that has already locked this event's row.
     * Because the event lock serialises all seat changes for the event, this cannot race another writer.
     */
    public void releaseExpiredLocked(long eventId, Instant now) {
        List<Reservation> expired = reservations.lockExpired(eventId, ReservationStatus.HELD, now);
        int seats = 0;
        for (Reservation r : expired) {
            r.setStatus(ReservationStatus.EXPIRED);
            r.setExpiresAt(null);
            r.setUpdatedAt(now);
            seats += r.getSeats();
        }
        if (seats > 0) {
            events.releaseSeats(eventId, seats);
        }
    }

    /** Background tidy-up. Correctness does not depend on it, because every write also releases expired holds. */
    @Scheduled(fixedDelayString = "${app.sweep-interval-ms:5000}")
    public void sweep() {
        for (Long eventId : reservations.findEventIdsWithExpired(ReservationStatus.HELD, Instant.now())) {
            try {
                tx.executeWithoutResult(status -> {
                    events.findByIdForUpdate(eventId);
                    releaseExpiredLocked(eventId, Instant.now());
                });
            } catch (RuntimeException e) {
                log.warn("could not release expired holds for event {}: {}", eventId, e.getMessage());
            }
        }
    }
}
