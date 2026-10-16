package com.campusflow.project;

import com.campusflow.account.SessionGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FinalReviewResource {
    private final FinalReviewService finalReview;
    private final SessionGuard sessions;

    public FinalReviewResource(FinalReviewService finalReview, SessionGuard sessions) {
        this.finalReview = finalReview;
        this.sessions = sessions;
    }

    @GetMapping("/api/projects/{projectId}/readiness")
    public SubmissionReadinessDTO readiness(@PathVariable @Min(1) long projectId) {
        return finalReview.readiness(sessions.currentActor(), projectId);
    }

    @PostMapping("/api/projects/{projectId}/final-review/submit")
    public ProjectDTO submit(@PathVariable @Min(1) long projectId, @Valid @RequestBody ProjectActionRequest request) {
        return finalReview.submit(sessions.currentActor(), projectId, request.expectedVersion());
    }

    @PostMapping("/api/projects/{projectId}/final-review/return")
    public ProjectDTO returnForChanges(@PathVariable @Min(1) long projectId,
                                       @Valid @RequestBody ReasonedProjectActionRequest request) {
        return finalReview.returnForChanges(sessions.currentActor(), projectId, request);
    }

    @PostMapping("/api/projects/{projectId}/final-review/accept")
    public EvaluationDTO accept(@PathVariable @Min(1) long projectId, @Valid @RequestBody EvaluationRequest request) {
        return finalReview.accept(sessions.currentActor(), projectId, request);
    }

    @GetMapping("/api/projects/{projectId}/evaluation")
    public EvaluationDTO evaluation(@PathVariable @Min(1) long projectId) {
        return finalReview.evaluation(sessions.currentActor(), projectId);
    }

    @GetMapping("/api/projects/{projectId}/submission-members")
    public List<SubmissionMemberDTO> submissionMembers(@PathVariable @Min(1) long projectId) {
        return finalReview.submissionMembers(sessions.currentActor(), projectId);
    }
}
