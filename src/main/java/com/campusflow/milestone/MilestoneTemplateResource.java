package com.campusflow.milestone;

import com.campusflow.account.SessionGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
public class MilestoneTemplateResource {

    private final MilestoneTemplateService templates;
    private final SessionGuard sessions;

    public MilestoneTemplateResource(MilestoneTemplateService templates, SessionGuard sessions) {
        this.templates = templates;
        this.sessions = sessions;
    }

    @GetMapping("/api/milestone-templates")
    public List<MilestoneTemplateDTO> list(
        @RequestParam(required = false) Long categoryId,
        @RequestParam(required = false) Boolean active
    ) {
        return templates.list(sessions.currentActor(), categoryId, active);
    }

    @GetMapping("/api/milestone-templates/{id}")
    public MilestoneTemplateDTO get(@PathVariable @Min(1) long id) {
        return templates.get(sessions.currentActor(), id);
    }

    @PostMapping("/api/milestone-templates")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public MilestoneTemplateDTO create(@Valid @RequestBody MilestoneTemplateDraft draft) {
        return templates.create(sessions.currentActor(), draft);
    }

    @PutMapping("/api/milestone-templates/{id}")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public MilestoneTemplateDTO update(@PathVariable @Min(1) long id, @Valid @RequestBody MilestoneTemplateUpdateRequest request) {
        return templates.update(sessions.currentActor(), id, request);
    }

    @DeleteMapping("/api/milestone-templates/{id}")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable @Min(1) long id, @RequestParam @Min(0) long expectedVersion) {
        templates.delete(sessions.currentActor(), id, expectedVersion);
    }

    @GetMapping("/api/projects/{id}/milestones/template-preview")
    public MilestoneTemplatePreviewDTO preview(
        @PathVariable @Min(1) long id,
        @RequestParam @Min(1) long templateId,
        @RequestParam @Pattern(regexp = "kk|ru|en") String locale
    ) {
        return templates.preview(sessions.currentActor(), id, templateId, locale);
    }

    @PostMapping("/api/projects/{id}/milestones/apply-template")
    @ResponseStatus(HttpStatus.CREATED)
    public List<MilestoneDTO> apply(@PathVariable @Min(1) long id, @Valid @RequestBody ApplyMilestoneTemplateRequest request) {
        return templates.apply(sessions.currentActor(), id, request);
    }
}
