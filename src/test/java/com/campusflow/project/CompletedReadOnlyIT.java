package com.campusflow.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import com.campusflow.attachment.AttachmentTestStorage;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class CompletedReadOnlyIT extends FinalReviewTestSupport {
    @DynamicPropertySource
    static void attachmentStorage(DynamicPropertyRegistry registry) {
        registry.add("campusflow.attachments.storage-directory", AttachmentTestStorage::directory);
    }

    @Test
    void allImplementedAggregateResourcesRemainReadableButRejectWrites() throws Exception {
        Fixture f = startedProject(false);
        long taskId = task(f, "DONE"), milestoneId = milestone(f, "COMPLETED");
        var commentCreated = mvc.perform(post("/api/comments").header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("projectId", f.id(),
                "text", "Saved before completion", "expectedVersion", version(f)))))
            .andReturn().getResponse();
        assertThat(commentCreated.getStatus()).isEqualTo(201);
        long commentId = body(commentCreated).path("id").asLong();
        var feedbackCreated = mvc.perform(post("/api/projects/{id}/feedback", f.id())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("text", "Standalone feedback before completion"))))
            .andReturn().getResponse();
        assertThat(feedbackCreated.getStatus()).isEqualTo(201);
        byte[] attachmentBytes = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        var attachmentCreated = mvc.perform(multipart("/api/attachments")
            .file(new MockMultipartFile("file", "saved.pdf", "application/pdf", attachmentBytes))
            .param("projectId", Long.toString(f.id())).header("Authorization", f.leader().bearer())).andReturn().getResponse();
        assertThat(attachmentCreated.getStatus()).isEqualTo(201);
        long attachmentId = body(attachmentCreated).path("id").asLong();
        long firstVersion = version(f);
        var submitted = mvc.perform(post("/api/projects/{id}/final-review/submit", f.id())
            .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", firstVersion)))).andReturn().getResponse();
        assertThat(submitted.getStatus()).isEqualTo(200);
        long reviewVersion = body(submitted).path("version").asLong();
        var accepted = mvc.perform(post("/api/projects/{id}/final-review/accept", f.id())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(rubric(reviewVersion)))).andReturn().getResponse();
        assertThat(accepted.getStatus()).isEqualTo(200);
        long completedVersion = version(f);

        for (String path : new String[] {"/api/projects/" + f.id(), "/api/projects/" + f.id() + "/history",
                "/api/projects/" + f.id() + "/readiness", "/api/projects/" + f.id() + "/evaluation",
                "/api/projects/" + f.id() + "/submission-members", "/api/tasks/" + taskId,
                "/api/tasks/" + taskId + "/history", "/api/milestones/" + milestoneId}) {
            assertThat(mvc.perform(get(path).header("Authorization", f.leader().bearer()))
                .andReturn().getResponse().getStatus()).as(path).isEqualTo(200);
        }
        assertThat(mvc.perform(get("/api/comments").param("projectId", Long.toString(f.id()))
            .header("Authorization", f.leader().bearer())).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/api/projects/{id}/feedback", f.id()).header("Authorization", f.leader().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/api/attachments").param("projectId", Long.toString(f.id()))
            .header("Authorization", f.leader().bearer())).andReturn().getResponse().getStatus()).isEqualTo(200);
        var savedFile = mvc.perform(get("/api/attachments/{id}/content", attachmentId)
            .header("Authorization", f.leader().bearer())).andReturn().getResponse();
        assertThat(savedFile.getStatus()).isEqualTo(200);
        assertThat(savedFile.getContentAsByteArray()).containsExactly(attachmentBytes);
        assertThat(mvc.perform(put("/api/projects/{id}", f.id()).header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("title", "Changed",
                "description", "Description", "categoryId", f.categoryId(), "startDate", "2026-10-01",
                "deadline", "2026-12-31", "expectedVersion", completedVersion))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(delete("/api/projects/{id}", f.id()).header("Authorization", f.leader().bearer())
            .param("expectedVersion", Long.toString(completedVersion))).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(put("/api/projects/{id}/mentor", f.id()).header("Authorization", f.admin().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("mentorId", f.mentor().id(),
                "expectedVersion", completedVersion)))).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(post("/api/projects/{id}/members", f.id()).header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("userId", f.member().id(),
                "expectedVersion", completedVersion)))).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(post("/api/tasks").header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("projectId", f.id(),
                "title", "Late", "description", "Description", "assigneeId", f.leader().id(), "priority", "HIGH",
                "deadline", "2026-11-30")))).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(post("/api/tasks/{id}/actions/reopen", taskId)
            .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", 0, "reason", "Late"))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(post("/api/milestones").header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("projectId", f.id(),
                "title", "Late", "description", "Description", "deadline", "2026-11-30"))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(post("/api/milestones/{id}/check", milestoneId)
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", 0))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(post("/api/comments").header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("projectId", f.id(),
                "text", "Late comment", "expectedVersion", completedVersion))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(put("/api/comments/{id}", commentId).header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("text", "Changed", "expectedVersion", 0))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(delete("/api/comments/{id}", commentId).param("expectedVersion", "0")
            .header("Authorization", f.admin().bearer())).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(post("/api/projects/{id}/feedback", f.id()).header("Authorization", f.mentor().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("text", "Late feedback"))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(put("/api/projects/{id}/problem-flag", f.id()).header("Authorization", f.mentor().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("flagged", false,
                "expectedVersion", completedVersion))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(multipart("/api/attachments").file(new MockMultipartFile("file", "late.pdf", "application/pdf", attachmentBytes))
            .param("projectId", Long.toString(f.id())).header("Authorization", f.leader().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(delete("/api/attachments/{id}", attachmentId).param("expectedVersion", "0")
            .header("Authorization", f.leader().bearer())).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(jdbc.queryForObject("select deleted_at is null and deleted_by_user_id is null from cf_file_attachment where id=?",
            Boolean.class, attachmentId)).isTrue();
        assertThat(jdbc.queryForObject("select deleted_at is null and deleted_by_user_id is null from cf_comment where id=?",
            Boolean.class, commentId)).isTrue();
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, f.id())).isEqualTo("COMPLETED");
        assertThat(count("cf_evaluation", f.id())).isEqualTo(1);
    }
}
