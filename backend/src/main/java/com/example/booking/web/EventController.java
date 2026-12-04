package com.example.booking.web;

import com.example.booking.domain.User;
import com.example.booking.dto.Dtos.CreateEventRequest;
import com.example.booking.dto.Dtos.EventView;
import com.example.booking.dto.Dtos.HoldRequest;
import com.example.booking.dto.Dtos.ReservationView;
import com.example.booking.service.AuthService;
import com.example.booking.service.EventService;
import com.example.booking.service.ReservationService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EventController {

    private final AuthService auth;
    private final EventService events;
    private final ReservationService reservations;

    public EventController(AuthService auth, EventService events, ReservationService reservations) {
        this.auth = auth;
        this.events = events;
        this.reservations = reservations;
    }

    @GetMapping("/api/events")
    public Map<String, List<EventView>> list(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        auth.authenticate(authorization);
        return Map.of("events", events.list());
    }

    @PostMapping("/api/events")
    public ResponseEntity<EventView> create(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody CreateEventRequest req) {
        User organiser = auth.authenticate(authorization);
        return ResponseEntity.status(HttpStatus.CREATED).body(events.create(organiser, req.name(), req.capacity()));
    }

    @GetMapping("/api/events/{id}")
    public EventView get(@RequestHeader(value = "Authorization", required = false) String authorization,
                         @PathVariable long id) {
        auth.authenticate(authorization);
        return events.get(id);
    }

    @PostMapping("/api/events/{id}/holds")
    public ResponseEntity<ReservationView> hold(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable long id,
            @RequestBody(required = false) HoldRequest req) {
        User user = auth.authenticate(authorization);
        Integer seats = req == null ? null : req.seats();
        return ResponseEntity.status(HttpStatus.CREATED).body(reservations.hold(user.getId(), id, seats));
    }
}
