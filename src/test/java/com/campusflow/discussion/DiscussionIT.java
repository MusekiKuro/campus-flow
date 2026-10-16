package com.campusflow.discussion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import tools.jackson.databind.node.ArrayNode;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class DiscussionIT extends DiscussionTestSupport {
    @Test
    void projectAndTaskContextsEnforceCurrentParentScope() throws Exception {
        Fixture f = fixture();
        long task = task(f, "TODO");
        long foreignTask = task(additionalProject(f), f.leader().id(), "TODO");

        var projectComment = mvc.perform(post("/api/comments").header("Authorization", f.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(comment(f.id(), "Project note", version(f)))))
            .andReturn().getResponse();
        assertThat(projectComment.getStatus()).isEqualTo(201);
        long projectCommentId = body(projectComment).path("id").asLong();
        assertThat(body(projectComment).path("taskId").isMissingNode()).isTrue();

        var taskComment = mvc.perform(post("/api/comments").header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(taskComment(f.id(), task, "Task note", version(f)))))
            .andReturn().getResponse();
        assertThat(taskComment.getStatus()).isEqualTo(201);
        long taskCommentId = body(taskComment).path("id").asLong();

        var projectList = mvc.perform(get("/api/comments").param("projectId", Long.toString(f.id()))
            .header("Authorization", f.member().bearer())).andReturn().getResponse();
        assertThat(projectList.getStatus()).isEqualTo(200);
        assertThat((ArrayNode) body(projectList)).hasSize(1);
        assertThat(body(projectList).get(0).path("id").asLong()).isEqualTo(projectCommentId);
        var taskList = mvc.perform(get("/api/comments").param("projectId", Long.toString(f.id()))
            .param("taskId", Long.toString(task)).header("Authorization", f.member().bearer()))
            .andReturn().getResponse();
        assertThat(taskList.getStatus()).isEqualTo(200);
        assertThat((ArrayNode) body(taskList)).hasSize(1);
        assertThat(body(taskList).get(0).path("id").asLong()).isEqualTo(taskCommentId);

        assertThat(mvc.perform(get("/api/comments").param("projectId", Long.toString(f.id()))
            .header("Authorization", f.outsider().bearer())).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(post("/api/comments").header("Authorization", f.outsider().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(comment(f.id(), "Hidden", version(f)))))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(post("/api/comments").header("Authorization", f.admin().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(comment(f.id(), "Admin text", version(f)))))
            .andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(post("/api/comments").header("Authorization", f.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(taskComment(f.id(), foreignTask, "Wrong parent", version(f)))))
            .andReturn().getResponse().getStatus()).isEqualTo(404);

        tx.executeWithoutResult(s -> jdbc.update("update cf_task set deleted_at=now(),deleted_by_user_id=?,updated_at=now(),updated_by_user_id=? where id=?",
            f.leader().id(), f.leader().id(), task));
        assertThat(mvc.perform(get("/api/comments").param("projectId", Long.toString(f.id()))
            .param("taskId", Long.toString(task)).header("Authorization", f.member().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(post("/api/comments").header("Authorization", f.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(taskComment(f.id(), task, "Deleted parent", version(f)))))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(post("/api/comments").header("Authorization", f.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(comment(f.id(), "   ", version(f)))))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void authorsCanEditInReviewButLeadersAndAdminCannotModerateThere() throws Exception {
        Fixture f = fixture();
        var outsideReview = mvc.perform(post("/api/comments").header("Authorization", f.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(comment(f.id(), "Original", version(f)))))
            .andReturn().getResponse();
        assertThat(outsideReview.getStatus()).isEqualTo(201);
        long outsideId = body(outsideReview).path("id").asLong();

        assertThat(mvc.perform(put("/api/comments/{id}", outsideId).header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("text", "Leader edit", "expectedVersion", 0))))
            .andReturn().getResponse().getStatus()).isEqualTo(403);
        var moderated = mvc.perform(put("/api/comments/{id}", outsideId).header("Authorization", f.admin().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("text", "Moderated", "expectedVersion", 0))))
            .andReturn().getResponse();
        assertThat(moderated.getStatus()).isEqualTo(200);
        assertThat(body(moderated).path("text").asString()).isEqualTo("Moderated");
        assertThat(mvc.perform(delete("/api/comments/{id}", outsideId).param("expectedVersion", "1")
            .header("Authorization", f.admin().bearer())).andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForObject("select author_id=? and deleted_by_user_id=? and deletion_reason is not null " +
            "and deleted_at is not null from cf_comment where id=?", Boolean.class,
            f.member().id(), f.admin().id(), outsideId)).isTrue();

        submitForFinalReview(f);
        var reviewComment = mvc.perform(post("/api/comments").header("Authorization", f.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(comment(f.id(), "Review note", version(f)))))
            .andReturn().getResponse();
        assertThat(reviewComment.getStatus()).isEqualTo(201);
        long reviewId = body(reviewComment).path("id").asLong();
        var authorEdit = mvc.perform(put("/api/comments/{id}", reviewId).header("Authorization", f.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("text", "Revised review note", "expectedVersion", 0))))
            .andReturn().getResponse();
        assertThat(authorEdit.getStatus()).isEqualTo(200);
        assertThat(body(authorEdit).path("version").asLong()).isEqualTo(1);
        assertThat(mvc.perform(put("/api/comments/{id}", reviewId).header("Authorization", f.admin().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("text", "Admin edit", "expectedVersion", 1))))
            .andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(delete("/api/comments/{id}", reviewId).param("expectedVersion", "1")
            .header("Authorization", f.admin().bearer())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(put("/api/comments/{id}", reviewId).header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("text", "Leader edit", "expectedVersion", 1))))
            .andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(delete("/api/comments/{id}", reviewId).param("expectedVersion", "0")
            .header("Authorization", f.member().bearer())).andReturn().getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void assignedMentorFeedbackIsImmutableScopedAndEmitsOneNewFeedbackEvent() throws Exception {
        Fixture f = fixture();
        submitForFinalReview(f);
        var first = mvc.perform(post("/api/projects/{projectId}/feedback", f.id())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("text", "First standalone feedback"))))
            .andReturn().getResponse();
        assertThat(first.getStatus()).isEqualTo(201);
        long firstFeedbackId = body(first).path("id").asLong();
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='NEW_FEEDBACK'",
            Integer.class, f.id())).isEqualTo(1);
        assertThat(mvc.perform(post("/api/projects/{projectId}/feedback", f.id()).header("Authorization", f.admin().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("text", "Impersonated"))))
            .andReturn().getResponse().getStatus()).isEqualTo(403);

        var reassigned = mvc.perform(put("/api/projects/{projectId}/mentor", f.id()).header("Authorization", f.admin().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("mentorId", f.replacement().id(),
                "expectedVersion", version(f))))).andReturn().getResponse();
        assertThat(reassigned.getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/api/projects/{projectId}/feedback", f.id()).header("Authorization", f.mentor().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(post("/api/projects/{projectId}/feedback", f.id()).header("Authorization", f.mentor().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("text", "Former mentor"))))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        var second = mvc.perform(post("/api/projects/{projectId}/feedback", f.id())
            .header("Authorization", f.replacement().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("text", "Second standalone feedback"))))
            .andReturn().getResponse();
        assertThat(second.getStatus()).isEqualTo(201);
        assertThat(mvc.perform(get("/api/projects/{projectId}/feedback", f.id()).header("Authorization", f.member().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='NEW_FEEDBACK'",
            Integer.class, f.id())).isEqualTo(2);

        var evaluation = mvc.perform(post("/api/projects/{id}/final-review/accept", f.id())
            .header("Authorization", f.replacement().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("ideaScore", 13, "implementationScore", 27, "taskScore", 18,
                "technicalScore", 17, "presentationScore", 14, "feedback", "Evaluation text", "expectedVersion", version(f)))))
            .andReturn().getResponse();
        assertThat(evaluation.getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='NEW_FEEDBACK'",
            Integer.class, f.id())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='EVALUATION_RECEIVED'",
            Integer.class, f.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select object_id from cf_outbox_event where project_id=? and event_type='NEW_FEEDBACK' " +
            "order by id limit 1", Long.class, f.id())).isEqualTo(firstFeedbackId);
        assertThat(jdbc.queryForObject("select bool_and(not (payload_json::text like '%standalone feedback%')) " +
            "from cf_outbox_event where project_id=? and event_type='NEW_FEEDBACK'", Boolean.class, f.id())).isTrue();
    }

    @Test
    void problemFlagTracksCurrentMentorAndDoesNotBlockFinalSubmission() throws Exception {
        Fixture f = fixture();
        var flagged = mvc.perform(put("/api/projects/{projectId}/problem-flag", f.id())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("flagged", true, "reason", "Dependency is blocked", "expectedVersion", version(f)))))
            .andReturn().getResponse();
        assertThat(flagged.getStatus()).isEqualTo(200);
        assertThat(body(flagged).path("problemFlag").asBoolean()).isTrue();
        assertThat(body(flagged).path("problemReason").asString()).isEqualTo("Dependency is blocked");
        assertThat(body(flagged).path("problemByUserId").asLong()).isEqualTo(f.mentor().id());
        assertThat(body(flagged).path("problemAt").isMissingNode()).isFalse();
        assertThat(mvc.perform(put("/api/projects/{projectId}/problem-flag", f.id())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("flagged", false, "expectedVersion", 0))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(put("/api/projects/{projectId}/problem-flag", f.id()).header("Authorization", f.member().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("flagged", false, "expectedVersion", version(f)))))
            .andReturn().getResponse().getStatus()).isEqualTo(403);

        var reassigned = mvc.perform(put("/api/projects/{projectId}/mentor", f.id()).header("Authorization", f.admin().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("mentorId", f.replacement().id(),
                "expectedVersion", version(f))))).andReturn().getResponse();
        assertThat(reassigned.getStatus()).isEqualTo(200);
        assertThat(mvc.perform(put("/api/projects/{projectId}/problem-flag", f.id()).header("Authorization", f.mentor().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("flagged", false, "expectedVersion", version(f)))))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        var cleared = mvc.perform(put("/api/projects/{projectId}/problem-flag", f.id())
            .header("Authorization", f.replacement().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("flagged", false, "expectedVersion", version(f)))))
            .andReturn().getResponse();
        assertThat(cleared.getStatus()).isEqualTo(200);
        var clearedBody = body(cleared);
        assertThat(clearedBody.path("problemFlag").asBoolean()).isFalse();
        assertThat(clearedBody.hasNonNull("problemReason")).isFalse();
        assertThat(clearedBody.hasNonNull("problemByUserId")).isFalse();
        assertThat(clearedBody.hasNonNull("problemAt")).isFalse();
        assertThat(jdbc.queryForObject("select problem_reason is null and problem_by_user_id is null and problem_at is null from cf_project where id=?",
            Boolean.class, f.id())).isTrue();

        var invalid = mvc.perform(put("/api/projects/{projectId}/problem-flag", f.id())
            .header("Authorization", f.replacement().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("flagged", true, "reason", "   ", "expectedVersion", version(f)))))
            .andReturn().getResponse();
        assertThat(invalid.getStatus()).isEqualTo(400);
        var flaggedAgain = mvc.perform(put("/api/projects/{projectId}/problem-flag", f.id())
            .header("Authorization", f.replacement().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("flagged", true, "reason", "Still blocked", "expectedVersion", version(f)))))
            .andReturn().getResponse();
        assertThat(flaggedAgain.getStatus()).isEqualTo(200);
        submitForFinalReview(f);
        assertThat(jdbc.queryForObject("select status='REVIEW' and problem_flag from cf_project where id=?", Boolean.class, f.id())).isTrue();
    }
}
