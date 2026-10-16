package com.campusflow.discussion;

import com.campusflow.account.SessionGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DiscussionResource {
    private final CommentService comments;
    private final MentorFeedbackService feedback;
    private final SessionGuard sessions;

    public DiscussionResource(CommentService comments, MentorFeedbackService feedback, SessionGuard sessions) {
        this.comments = comments;
        this.feedback = feedback;
        this.sessions = sessions;
    }

    @GetMapping("/api/comments")
    public List<CommentDTO> listComments(@RequestParam @Min(1) long projectId,
                                         @RequestParam(required = false) @Positive Long taskId) {
        return comments.list(sessions.currentActor(), projectId, taskId);
    }

    @PostMapping("/api/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentDTO createComment(@Valid @RequestBody CommentRequest request) {
        return comments.create(sessions.currentActor(), request);
    }

    @PutMapping("/api/comments/{id}")
    public CommentDTO updateComment(@PathVariable @Min(1) long id, @Valid @RequestBody CommentUpdateRequest request) {
        return comments.update(sessions.currentActor(), id, request);
    }

    @DeleteMapping("/api/comments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteComment(@PathVariable @Min(1) long id, @RequestParam @Min(0) long expectedVersion) {
        comments.delete(sessions.currentActor(), id, expectedVersion);
    }

    @GetMapping("/api/projects/{projectId}/feedback")
    public List<MentorFeedbackDTO> listFeedback(@PathVariable @Min(1) long projectId) {
        return feedback.list(sessions.currentActor(), projectId);
    }

    @PostMapping("/api/projects/{projectId}/feedback")
    @ResponseStatus(HttpStatus.CREATED)
    public MentorFeedbackDTO createFeedback(@PathVariable @Min(1) long projectId,
                                            @Valid @RequestBody FeedbackRequest request) {
        return feedback.create(sessions.currentActor(), projectId, request);
    }
}
