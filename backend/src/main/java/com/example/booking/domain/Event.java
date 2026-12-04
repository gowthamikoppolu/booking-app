package com.example.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Check;

@Entity
@Table(name = "events")
// Database backstop for G1: the database refuses any write that would push seats over capacity.
@Check(constraints = "reserved >= 0 AND reserved <= capacity")
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false)
    private int capacity;

    /**
     * Seats taken by holds and bookings, including holds whose TTL has passed but were not yet released.
     * Changed only in the same transaction as the reservation rows it accounts for (G5).
     */
    @Column(nullable = false)
    private int reserved;

    @Column(nullable = false)
    private Long organiserId;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected Event() {
        // required by JPA
    }

    public Event(String name, int capacity, long organiserId) {
        this.name = name;
        this.capacity = capacity;
        this.reserved = 0;
        this.organiserId = organiserId;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public int getCapacity() {
        return capacity;
    }

    public int getReserved() {
        return reserved;
    }

    public Long getOrganiserId() {
        return organiserId;
    }
}
