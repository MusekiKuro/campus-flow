package com.campusflow.account;

import com.campusflow.access.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/categories")
public class CategoryResource {

    private final CategoryAdministrationService categories;
    private final SessionGuard guard;

    public CategoryResource(CategoryAdministrationService categories, SessionGuard guard) {
        this.categories = categories;
        this.guard = guard;
    }

    @GetMapping
    public List<CategoryDTO> list(@RequestParam(required = false) Boolean active) {
        return categories.list(active);
    }

    @GetMapping("/{id}")
    public CategoryDTO get(@PathVariable @Min(1) long id) {
        return categories.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryDTO create(@Valid @RequestBody CategoryDraft request) {
        return categories.create(guard.currentActor(), request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public CategoryDTO update(@PathVariable @Min(1) long id, @Valid @RequestBody CategoryUpdateRequest request) {
        return categories.update(guard.currentActor(), id, request);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable @Min(1) long id, @RequestParam @Min(0) long expectedVersion) {
        categories.delete(guard.currentActor(), id, expectedVersion);
    }
}
