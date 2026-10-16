package com.campusflow.account;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class SessionResource {
    private final SessionService sessions;
    private final UserAdministrationService users;
    private final SessionGuard guard;

    public SessionResource(SessionService sessions, UserAdministrationService users, SessionGuard guard) {
        this.sessions = sessions; this.users = users; this.guard = guard;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountDTO register(@Valid @RequestBody RegisterRequest request) { return users.register(request); }

    @PostMapping("/login")
    public LoginResult login(@Valid @RequestBody LoginRequest request) {
        return sessions.login(request.email(), request.password());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout() { sessions.logout(guard.currentActor()); }
}
