package com.example.booking.web;

import com.example.booking.domain.User;
import com.example.booking.dto.Dtos.LoginRequest;
import com.example.booking.dto.Dtos.SignupRequest;
import com.example.booking.dto.Dtos.UserView;
import com.example.booking.service.AuthService;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/signup")
    public ResponseEntity<UserView> signup(@RequestBody SignupRequest req) {
        User user = auth.signup(req.email(), req.password(), req.role());
        return ResponseEntity.status(HttpStatus.CREATED).body(view(user));
    }

    @PostMapping("/login")
    public Map<String, String> login(@RequestBody LoginRequest req) {
        return Map.of("token", auth.login(req.email(), req.password()));
    }

    @GetMapping("/me")
    public UserView me(@RequestHeader(value = "Authorization", required = false) String authorization) {
        return view(auth.authenticate(authorization));
    }

    static UserView view(User user) {
        return new UserView(user.getId(), user.getEmail(), user.getRole().name().toLowerCase(Locale.ROOT));
    }
}
