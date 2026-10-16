package com.campusflow.account;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/account")
public class AccountResource {
    private final UserAdministrationService users;
    private final SessionGuard guard;

    public AccountResource(UserAdministrationService users, SessionGuard guard) {
        this.users = users; this.guard = guard;
    }

    @GetMapping
    public AccountDTO get() { return users.profile(guard.currentActor()); }

    @PutMapping
    public AccountDTO update(@Valid @RequestBody ProfileRequest request) {
        return users.updateProfile(guard.currentActor(), request);
    }
}
