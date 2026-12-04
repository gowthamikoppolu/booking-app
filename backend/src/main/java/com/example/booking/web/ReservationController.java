package com.example.booking.web;

import com.example.booking.domain.User;
import com.example.booking.dto.Dtos.ReservationView;
import com.example.booking.dto.Dtos.StoredResponse;
import com.example.booking.service.AuthService;
import com.example.booking.service.ReservationService;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReservationController {

    private final AuthService auth;
    private final ReservationService reservations;

    public ReservationController(AuthService auth, ReservationService reservations) {
        this.auth = auth;
        this.reservations = reservations;
    }

    @PostMapping("/api/reservations/{id}/confirm")
    public ResponseEntity<String> confirm(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable long id) {
        User user = auth.authenticate(authorization);
        StoredResponse stored = reservations.confirm(user.getId(), id, idempotencyKey);
        // Return the stored JSON exactly, so a retry gets byte-for-byte the same response.
        return ResponseEntity.status(stored.status())
                .contentType(MediaType.APPLICATION_JSON)
                .body(stored.body());
    }

    @PostMapping("/api/reservations/{id}/cancel")
    public ReservationView cancel(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable long id) {
        User user = auth.authenticate(authorization);
        return reservations.cancel(user.getId(), id);
    }

    @GetMapping("/api/me/reservations")
    public Map<String, List<ReservationView>> mine(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        User user = auth.authenticate(authorization);
        return Map.of("reservations", reservations.mine(user.getId()));
    }
}
