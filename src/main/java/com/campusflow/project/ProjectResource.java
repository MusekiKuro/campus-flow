package com.campusflow.project;

import com.campusflow.account.SessionGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class ProjectResource {
    private final ProjectService projects;
    private final ProjectMembershipService memberships;
    private final InitialReviewService review;
    private final ProjectQueryService query;
    private final SessionGuard guard;
    public ProjectResource(ProjectService projects, ProjectMembershipService memberships, InitialReviewService review,
                           ProjectQueryService query, SessionGuard guard) {
        this.projects = projects; this.memberships = memberships; this.review = review; this.query = query; this.guard = guard;
    }

    @GetMapping("/api/projects")
    public PageProjectSummaryDTO list(@RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size,
                                      @RequestParam(defaultValue = "id,asc") String sort,
                                      @RequestParam(required = false) String search,
                                      @RequestParam(required = false) com.campusflow.domain.enumeration.ProjectStatus status,
                                      @RequestParam(required = false) Long categoryId,
                                      @RequestParam(required = false) Long mentorId,
                                      @RequestParam(required = false) Boolean mentorAssigned,
                                      @RequestParam(required = false) Long teamId) {
        return query.search(guard.currentActor(), page, size, sort, search, status, categoryId, mentorId, mentorAssigned, teamId);
    }

    @PostMapping("/api/projects") @ResponseStatus(HttpStatus.CREATED)
    public ProjectDTO create(@Valid @RequestBody ProjectDraft draft) { return projects.create(guard.currentActor(), draft); }

    @GetMapping("/api/projects/{id}")
    public ProjectDTO get(@PathVariable @Min(1) long id) { return projects.get(guard.currentActor(), id); }

    @GetMapping("/api/projects/{projectId}/summary")
    public ProjectSummaryDTO summary(@PathVariable @Min(1) long projectId) {
        return query.getSummary(guard.currentActor(), projectId);
    }

    @PutMapping("/api/projects/{id}")
    public ProjectDTO update(@PathVariable @Min(1) long id, @Valid @RequestBody ProjectUpdateRequest request) {
        return projects.update(guard.currentActor(), id, request);
    }

    @DeleteMapping("/api/projects/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable @Min(1) long id, @RequestParam @Min(0) long expectedVersion,
                       @RequestParam(required = false) String reason) {
        projects.delete(guard.currentActor(), id, expectedVersion, reason);
    }

    @PostMapping("/api/projects/{projectId}/actions/submit")
    public ProjectDTO submit(@PathVariable @Min(1) long projectId, @Valid @RequestBody ProjectActionRequest request) {
        return review.transition(guard.currentActor(), projectId, InitialAction.SUBMIT, request.expectedVersion(), null);
    }
    @PostMapping("/api/projects/{projectId}/actions/withdraw")
    public ProjectDTO withdraw(@PathVariable @Min(1) long projectId, @Valid @RequestBody ProjectActionRequest request) {
        return review.transition(guard.currentActor(), projectId, InitialAction.WITHDRAW, request.expectedVersion(), null);
    }
    @PostMapping("/api/projects/{projectId}/actions/approve")
    public ProjectDTO approve(@PathVariable @Min(1) long projectId, @Valid @RequestBody ProjectActionRequest request) {
        return review.transition(guard.currentActor(), projectId, InitialAction.APPROVE, request.expectedVersion(), null);
    }
    @PostMapping("/api/projects/{projectId}/actions/reject")
    public ProjectDTO reject(@PathVariable @Min(1) long projectId, @Valid @RequestBody ReasonedProjectActionRequest request) {
        return review.transition(guard.currentActor(), projectId, InitialAction.REJECT, request.expectedVersion(), request.reason());
    }
    @PostMapping("/api/projects/{projectId}/actions/revise")
    public ProjectDTO revise(@PathVariable @Min(1) long projectId, @Valid @RequestBody ProjectActionRequest request) {
        return review.transition(guard.currentActor(), projectId, InitialAction.REVISE, request.expectedVersion(), null);
    }
    @PostMapping("/api/projects/{projectId}/actions/start")
    public ProjectDTO start(@PathVariable @Min(1) long projectId, @Valid @RequestBody ProjectActionRequest request) {
        return review.transition(guard.currentActor(), projectId, InitialAction.START, request.expectedVersion(), null);
    }

    @PutMapping("/api/projects/{projectId}/mentor")
    public ProjectDTO assignMentor(@PathVariable @Min(1) long projectId, @Valid @RequestBody MentorAssignmentRequest request) {
        return review.assignMentor(guard.currentActor(), projectId, request);
    }

    @GetMapping("/api/projects/{projectId}/members")
    public List<ProjectMemberDTO> members(@PathVariable @Min(1) long projectId) {
        return memberships.members(guard.currentActor(), projectId);
    }
    @PostMapping("/api/projects/{projectId}/members") @ResponseStatus(HttpStatus.CREATED)
    public ProjectMemberDTO addMember(@PathVariable @Min(1) long projectId, @Valid @RequestBody ProjectMemberAddRequest request) {
        return memberships.addMember(guard.currentActor(), projectId, request.userId(), request.expectedVersion());
    }
    @GetMapping("/api/projects/{projectId}/history")
    public List<ProjectHistoryDTO> history(@PathVariable @Min(1) long projectId) {
        return projects.history(guard.currentActor(), projectId);
    }
}
