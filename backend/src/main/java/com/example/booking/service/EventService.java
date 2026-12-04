package com.example.booking.service;

import com.example.booking.common.ApiException;
import com.example.booking.domain.Event;
import com.example.booking.domain.ReservationStatus;
import com.example.booking.domain.Role;
import com.example.booking.domain.User;
import com.example.booking.dto.Dtos.EventView;
import com.example.booking.repository.EventRepository;
import com.example.booking.repository.ReservationRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventService {

    private static final int MAX_CAPACITY = 100_000;

    private final EventRepository events;
    private final ReservationRepository reservations;

    public EventService(EventRepository events, ReservationRepository reservations) {
        this.events = events;
        this.reservations = reservations;
    }

    @Transactional
    public EventView create(User organiser, String rawName, Integer capacity) {
        if (organiser.getRole() != Role.ORGANISER) {
            throw new ApiException(403, "forbidden", "Only organisers can create events");
        }
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty() || name.length() > 120) {
            throw new ApiException(400, "invalid_name", "Name must be 1 to 120 characters");
        }
        if (capacity == null || capacity < 1 || capacity > MAX_CAPACITY) {
            throw new ApiException(400, "invalid_capacity", "Capacity must be a whole number from 1 to " + MAX_CAPACITY);
        }
        Event event = events.save(new Event(name, capacity, organiser.getId()));
        return view(event, Instant.now());
    }

    @Transactional(readOnly = true)
    public List<EventView> list() {
        Instant now = Instant.now();
        return events.findAll(Sort.by("id")).stream().map(e -> view(e, now)).toList();
    }

    @Transactional(readOnly = true)
    public EventView get(long id) {
        Event event = events.findById(id)
                .orElseThrow(() -> new ApiException(404, "event_not_found", "No such event"));
        return view(event, Instant.now());
    }

    /**
     * Availability is computed from the reservation rows, never from a cached number.
     * Holds past their TTL are excluded, so the answer is correct even before the sweeper has run.
     */
    private EventView view(Event e, Instant now) {
        long active = reservations.sumLive(e.getId(), ReservationStatus.HELD, now);
        long confirmed = reservations.sumLive(e.getId(), ReservationStatus.CONFIRMED, now);
        long expiredUnreleased = reservations.sumExpired(e.getId(), ReservationStatus.HELD, now);
        boolean reconciled = e.getReserved() == active + confirmed + expiredUnreleased;
        return new EventView(e.getId(), e.getName(), e.getCapacity(),
                e.getCapacity() - active - confirmed, active, confirmed, reconciled);
    }
}
