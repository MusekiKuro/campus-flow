package com.campusflow.milestone;

import com.campusflow.account.SessionGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class MilestoneResource {
    private final MilestoneService milestones;
    private final SessionGuard sessions;

    public MilestoneResource(MilestoneService milestones, SessionGuard sessions) {
        this.milestones = milestones; this.sessions = sessions;
    }

    @GetMapping("/api/milestones")
    public List<MilestoneDTO> list(@RequestParam @Min(1) long projectId) {
        return milestones.list(sessions.currentActor(), projectId);
    }

    @PostMapping("/api/milestones") @ResponseStatus(HttpStatus.CREATED)
    public MilestoneDTO create(@Valid @RequestBody MilestoneDraft draft) {
        return milestones.create(sessions.currentActor(), draft);
    }

    @GetMapping("/api/milestones/{id}")
    public MilestoneDTO get(@PathVariable @Min(1) long id) {
        return milestones.get(sessions.currentActor(), id);
    }

    @PutMapping("/api/milestones/{id}")
    public MilestoneDTO change(@PathVariable @Min(1) long id, @Valid @RequestBody MilestoneChangeRequest request) {
        return milestones.change(sessions.currentActor(), id, request);
    }

    @DeleteMapping("/api/milestones/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable @Min(1) long id, @RequestParam @Min(0) long expectedVersion) {
        milestones.delete(sessions.currentActor(), id, expectedVersion);
    }

    @PostMapping("/api/milestones/{id}/actions/start")
    public MilestoneDTO start(@PathVariable @Min(1) long id, @Valid @RequestBody MilestoneActionRequest request) {
        return milestones.start(sessions.currentActor(), id, request);
    }

    @PostMapping("/api/milestones/{id}/actions/complete")
    public MilestoneDTO complete(@PathVariable @Min(1) long id, @Valid @RequestBody MilestoneActionRequest request) {
        return milestones.complete(sessions.currentActor(), id, request);
    }

    @PostMapping("/api/milestones/{id}/actions/reopen")
    public MilestoneDTO reopen(@PathVariable @Min(1) long id, @Valid @RequestBody MilestoneActionRequest request) {
        return milestones.reopen(sessions.currentActor(), id, request);
    }

    @PostMapping("/api/milestones/{id}/check")
    public MilestoneDTO check(@PathVariable @Min(1) long id, @Valid @RequestBody MilestoneCheckRequest request) {
        return milestones.check(sessions.currentActor(), id, request);
    }
}
