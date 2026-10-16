package com.campusflow.account;

import com.campusflow.domain.enumeration.GlobalRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/users")
@PreAuthorize("hasAuthority('ROLE_ADMIN')")
public class UserAdministrationResource {
    private final UserAdministrationService users;
    private final SessionGuard guard;

    public UserAdministrationResource(UserAdministrationService users, SessionGuard guard) {
        this.users = users; this.guard = guard;
    }

    @GetMapping
    public PageAdminUserDTO list(@RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) int size,
            @RequestParam(required = false) GlobalRole role,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(required = false) String sort) {
        return users.list(page, size, role, enabled, sort);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminUserDTO create(@Valid @RequestBody AdminUserCreateRequest request) {
        return users.create(guard.currentActor(), request);
    }

    @GetMapping("/{id}")
    public AdminUserDTO get(@PathVariable long id) { return users.get(id); }

    @PutMapping("/{id}")
    public AdminUserDTO update(@PathVariable long id, @Valid @RequestBody AdminUserUpdateRequest request) {
        return users.update(guard.currentActor(), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id, @RequestParam @Min(0) long expectedVersion) {
        users.delete(guard.currentActor(), id, expectedVersion);
    }
}
