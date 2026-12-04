package com.example.booking.repository;

import com.example.booking.domain.Event;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EventRepository extends JpaRepository<Event, Long> {

    /** SELECT ... FOR UPDATE: other transactions on this event wait until ours commits or rolls back. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Event e where e.id = :id")
    Optional<Event> findByIdForUpdate(@Param("id") long id);

    /**
     * The no-oversell check (G1). The database evaluates "does it fit?" and the increment in one statement.
     * Returns 1 if the seats were taken, 0 if they did not fit.
     */
    @Modifying
    @Query("update Event e set e.reserved = e.reserved + :n where e.id = :id and e.reserved + :n <= e.capacity")
    int reserveSeats(@Param("id") long id, @Param("n") int n);

    /** Gives seats back. Only called for reservations that were actually counted. */
    @Modifying
    @Query("update Event e set e.reserved = e.reserved - :n where e.id = :id")
    int releaseSeats(@Param("id") long id, @Param("n") int n);

    @Query("select e.capacity - e.reserved from Event e where e.id = :id")
    int remainingSeats(@Param("id") long id);
}
