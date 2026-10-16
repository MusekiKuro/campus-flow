package com.campusflow.project;

import java.time.Instant;

record SubmissionMemberDTO(int submissionNumber, UserSummaryDTO user, boolean wasLeader) {}

record EvaluationDTO(long id, long projectId, UserSummaryDTO mentor, int ideaScore, int implementationScore,
                     int taskScore, int technicalScore, int presentationScore, int totalScore,
                     String feedback, Instant createdAt, Instant updatedAt, long version) {}
