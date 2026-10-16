package com.campusflow.discussion;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

record DiscussionUserDTO(long id, String firstName, String lastName) {}

record CommentDTO(long id, long projectId, @JsonInclude(JsonInclude.Include.NON_NULL) Long taskId,
                  DiscussionUserDTO author, String text, long version, Instant createdAt, Instant updatedAt) {}

record MentorFeedbackDTO(long id, long projectId, DiscussionUserDTO mentor, String text, Instant createdAt) {}
