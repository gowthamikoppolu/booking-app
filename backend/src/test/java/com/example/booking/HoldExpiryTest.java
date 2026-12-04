package com.example.booking;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.example.booking.common.ApiException;
import com.example.booking.domain.Event;
import com.example.booking.domain.User;
import com.example.booking.dto.Dtos.ReservationView;
import com.example.booking.repository.EventRepository;
import com.example.booking.service.AuthService;
import com.example.booking.service.EventService;
import com.example.booking.service.ExpiryService;
import com.example.booking.service.ReservationService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** G2: holds release themselves. Uses a 1-second TTL and a sweeper interval too long to fire during the test. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:expiry;MODE=MySQL;LOCK_TIMEOUT=10000;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.hold-ttl-seconds=1",
        "app.sweep-interval-ms=600000"
})
class HoldExpiryTest {

    @Autowired AuthService auth;
    @Autowired EventService events;
    @Autowired ReservationService reservations;
    @Autowired ExpiryService expiry;
    @Autowired EventRepository eventRepo;

    private User newUser(String role) {
        return auth.signup("u-" + UUID.randomUUID() + "@example.com", "password123", role);
    }

    @Test
    void expired_hold_frees_its_seats_for_the_next_hold() throws InterruptedException {
        User org = newUser("organiser");
        long ev = events.create(org, "Bus", 2).id();
        User a = newUser("user");
        User b = newUser("user");

        reservations.hold(a.getId(), ev, 2);
        assertThrows(ApiException.class, () -> reservations.hold(b.getId(), ev, 1));

        Thread.sleep(1200); // past the 1-second TTL
        assertEquals(2, events.get(ev).available()); // visible without any write
        assertDoesNotThrow(() -> reservations.hold(b.getId(), ev, 2)); // released on write
    }

    @Test
    void sweeper_releases_seats_with_no_request_at_all() throws InterruptedException {
        User org = newUser("organiser");
        long ev = events.create(org, "Workshop", 3).id();
        reservations.hold(newUser("user").getId(), ev, 3);

        Thread.sleep(1200);
        expiry.sweep();

        Event row = eventRepo.findById(ev).orElseThrow();
        assertEquals(0, row.getReserved());
        assertEquals(3, events.get(ev).available());
    }

    @Test
    void an_expired_hold_cannot_be_confirmed() throws InterruptedException {
        User org = newUser("organiser");
        long ev = events.create(org, "Gig", 2).id();
        User u = newUser("user");
        ReservationView hold = reservations.hold(u.getId(), ev, 2);

        Thread.sleep(1200);
        ApiException e = assertThrows(ApiException.class,
                () -> reservations.confirm(u.getId(), hold.id(), "late-key"));
        assertEquals(410, e.status());
        assertEquals(2, events.get(ev).available());
    }
}
