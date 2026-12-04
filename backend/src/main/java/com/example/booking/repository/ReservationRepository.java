package com.example.booking.repository;

import com.example.booking.domain.Reservation;
import com.example.booking.domain.ReservationStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") long id);

    /** Only the event id, read without a lock. Used to take locks in the right order. */
    @Query("select r.eventId from Reservation r where r.id = :id")
    Optional<Long> findEventIdById(@Param("id") long id);

    /** Expired holds for one event, locked so a concurrent confirm cannot change them underneath us. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.eventId = :eventId and r.status = :status and r.expiresAt <= :now")
    List<Reservation> lockExpired(@Param("eventId") long eventId,
                                  @Param("status") ReservationStatus status,
                                  @Param("now") Instant now);

    /**
     * Seats that count right now: holds not yet expired, and all bookings (expiresAt is null).
     */
    @Query("select coalesce(sum(r.seats), 0) from Reservation r "
            + "where r.eventId = :eventId and r.status = :status and (r.expiresAt is null or r.expiresAt > :now)")
    long sumLive(@Param("eventId") long eventId,
                 @Param("status") ReservationStatus status,
                 @Param("now") Instant now);

    /** Holds whose TTL passed but that are still counted in events.reserved. Used for the reconcile check. */
    @Query("select coalesce(sum(r.seats), 0) from Reservation r "
            + "where r.eventId = :eventId and r.status = :status and r.expiresAt <= :now")
    long sumExpired(@Param("eventId") long eventId,
                    @Param("status") ReservationStatus status,
                    @Param("now") Instant now);

    @Query("select distinct r.eventId from Reservation r where r.status = :status and r.expiresAt <= :now")
    List<Long> findEventIdsWithExpired(@Param("status") ReservationStatus status, @Param("now") Instant now);

    List<Reservation> findByUserIdOrderByIdDesc(long userId);
}
