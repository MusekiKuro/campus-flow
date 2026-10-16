package com.campusflow.attachment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.domain.enumeration.GlobalRole;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

class AttachmentIT extends AttachmentTestSupport {

    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void uploadsAndDownloadsAllSixStructurallyValidTypes() throws Exception {
        Fixture fixture = fixture();
        for (FileSample sample : validSamples()) {
            MvcResult uploaded = upload(fixture, fixture.leader(), sample);
            assertThat(uploaded.getResponse().getStatus()).as(sample.filename()).isEqualTo(201);
            var metadata = body(uploaded);
            assertThat(metadata.path("fileName").asString()).isEqualTo(sample.filename());
            assertThat(metadata.path("mediaType").asString()).isEqualTo(sample.mediaType());
            assertThat(metadata.path("sizeBytes").asLong()).isEqualTo(sample.bytes().length);
            assertThat(metadata.has("storageKey")).isFalse();
            assertThat(metadata.has("url")).isFalse();

            MvcResult downloaded = download(metadata.path("id").asLong(), fixture.leader());
            assertThat(downloaded.getResponse().getStatus()).isEqualTo(200);
            assertThat(downloaded.getResponse().getContentAsByteArray()).containsExactly(sample.bytes());
        }
    }

    @Test
    void acceptsExactlyTwentyMiBAndRejectsOneMoreByte() throws Exception {
        Fixture fixture = fixture();
        MvcResult accepted = upload(fixture, fixture.leader(), new FileSample("boundary.pdf", "application/pdf", pdf(MAX_BYTES)));
        assertThat(accepted.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(accepted).path("sizeBytes").asLong()).isEqualTo(20_971_520L);
        int countBefore = attachmentCount(fixture);
        int blobsBefore = AttachmentTestStorage.blobCount();

        MvcResult rejected = upload(fixture, fixture.leader(), new FileSample("too-large.pdf", "application/pdf", pdf(MAX_BYTES + 1)));
        assertThat(rejected.getResponse().getStatus()).isEqualTo(413);
        assertThat(attachmentCount(fixture)).isEqualTo(countBefore);
        assertThat(AttachmentTestStorage.blobCount()).isEqualTo(blobsBefore);
    }

    @Test
    void rejectsUnsupportedNamesAndExtensionMimeContentMismatches() throws Exception {
        Fixture fixture = fixture();
        List<FileSample> invalid = List.of(
            new FileSample("report.exe", "application/pdf", pdf(256)),
            new FileSample("report.pdf", "image/png", pdf(256)),
            new FileSample("image.png", "image/png", pdf(256)),
            new FileSample("document.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", pdf(256)),
            new FileSample("broken.zip", "application/zip", new byte[] { 'P', 'K', 3, 4 })
        );
        int blobsBefore = AttachmentTestStorage.blobCount();
        for (FileSample sample : invalid) {
            MvcResult rejected = upload(fixture, fixture.leader(), sample);
            assertThat(rejected.getResponse().getStatus()).as(sample.filename()).isEqualTo(400);
        }
        assertThat(attachmentCount(fixture)).isZero();
        assertThat(AttachmentTestStorage.blobCount()).isEqualTo(blobsBefore);
    }

    @Test
    void scopesProjectAndTaskListsAndHidesDownloadsAfterMembershipRevocation() throws Exception {
        Fixture fixture = fixture();
        long taskId = task(fixture, "TODO");
        long foreignTaskId = otherProjectTask(fixture);
        FileSample sample = validSamples()[0];
        var projectUpload = body(upload(fixture, fixture.leader(), sample));
        var taskUpload = body(upload(fixture.projectId(), taskId, fixture.leader(), sample));
        long projectAttachmentId = projectUpload.path("id").asLong();
        long taskAttachmentId = taskUpload.path("id").asLong();
        assertThat(projectUpload.has("taskId")).isFalse();
        assertThat(taskUpload.path("taskId").asLong()).isEqualTo(taskId);

        MvcResult all = list(fixture, fixture.leader(), null);
        assertThat(all.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(all).size()).isEqualTo(2);
        var projectListed = body(all).findParents("id").stream()
            .filter(attachment -> attachment.path("id").asLong() == projectAttachmentId).findFirst().orElseThrow();
        assertThat(projectListed.has("taskId")).isFalse();
        MvcResult scoped = list(fixture, fixture.leader(), taskId);
        assertThat(scoped.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(scoped).size()).isEqualTo(1);
        assertThat(body(scoped).get(0).path("id").asLong()).isEqualTo(taskAttachmentId);
        assertThat(body(scoped).get(0).path("taskId").asLong()).isEqualTo(taskId);

        MvcResult crossed = upload(fixture.projectId(), foreignTaskId, fixture.leader(), sample);
        assertThat(crossed.getResponse().getStatus()).isEqualTo(404);
        assertThat(attachmentCount(fixture)).isEqualTo(2);
        assertThat(download(projectAttachmentId, fixture.member()).getResponse().getStatus()).isEqualTo(200);
        assertThat(download(taskAttachmentId, fixture.member()).getResponse().getStatus()).isEqualTo(200);

        tx.executeWithoutResult(status -> jdbc.update(
            "update cf_project_member set left_at=now(),left_by_user_id=? where project_id=? and user_id=? and left_at is null",
            fixture.leader().id(), fixture.projectId(), fixture.member().id()));
        assertThat(download(projectAttachmentId, fixture.member()).getResponse().getStatus()).isEqualTo(404);
        assertThat(download(taskAttachmentId, fixture.member()).getResponse().getStatus()).isEqualTo(404);
        assertThat(list(fixture, fixture.unselected(), null).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void onlyCurrentProjectActorsCanWriteAndClosedTeamsRemainReadOnly() throws Exception {
        Fixture fixture = fixture();
        FileSample sample = validSamples()[0];
        MvcResult leaderUpload = upload(fixture, fixture.leader(), sample);
        assertThat(leaderUpload.getResponse().getStatus()).isEqualTo(201);
        assertThat(upload(fixture, fixture.member(), sample).getResponse().getStatus()).isEqualTo(201);
        assertThat(upload(fixture, fixture.unselected(), sample).getResponse().getStatus()).isEqualTo(404);
        assertThat(upload(fixture, fixture.mentor(), sample).getResponse().getStatus()).isEqualTo(201);
        assertThat(upload(fixture, fixture.admin(), sample).getResponse().getStatus()).isEqualTo(201);

        tx.executeWithoutResult(status -> jdbc.update("update cf_project set mentor_id=?,version=version+1,updated_at=now() where id=?",
            fixture.replacement().id(), fixture.projectId()));
        assertThat(upload(fixture, fixture.mentor(), sample).getResponse().getStatus()).isEqualTo(404);
        assertThat(upload(fixture, fixture.replacement(), sample).getResponse().getStatus()).isEqualTo(201);

        tx.executeWithoutResult(status -> {
            jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=?,version=version+1 " +
                "where project_id=? and left_at is null", fixture.admin().id(), fixture.projectId());
            jdbc.update("update cf_project set status='COMPLETED',version=version+1,updated_at=now(),updated_by_user_id=? where id=?",
                fixture.admin().id(), fixture.projectId());
            jdbc.update("update cf_team_member set left_at=now(),left_by_user_id=?,version=version+1 " +
                "where team_id=? and role='MEMBER' and left_at is null", fixture.admin().id(), fixture.teamId());
        });
        var closed = mvc.perform(post("/api/admin/teams/{teamId}/close", fixture.teamId())
            .header("Authorization", fixture.admin().bearer()).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(java.util.Map.of("expectedVersion", 0)))).andReturn().getResponse();
        assertThat(closed.getStatus()).isEqualTo(200);
        assertThat(upload(fixture, fixture.admin(), sample).getResponse().getStatus()).isEqualTo(404);
        assertThat(list(fixture, fixture.admin(), null).getResponse().getStatus()).isEqualTo(200);
        assertThat(download(body(leaderUpload).path("id").asLong(), fixture.admin()).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void uploaderAndAdminCanSoftDeleteButOtherParticipantsCannot() throws Exception {
        Fixture fixture = fixture();
        long uploaderFileId = body(upload(fixture, fixture.leader(), validSamples()[0])).path("id").asLong();
        assertThat(delete(uploaderFileId, fixture.member(), 999).getResponse().getStatus()).isEqualTo(403);
        assertThat(delete(uploaderFileId, fixture.leader(), 1).getResponse().getStatus()).isEqualTo(409);
        assertThat(delete(uploaderFileId, fixture.leader(), 0).getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbcTemplate.queryForObject("select deleted_at is not null and deleted_by_user_id=? from cf_file_attachment where id=?",
            Boolean.class, fixture.leader().id(), uploaderFileId)).isTrue();
        assertThat(download(uploaderFileId, fixture.leader()).getResponse().getStatus()).isEqualTo(404);
        assertThat(AttachmentTestStorage.blobCount()).isEqualTo(1);

        long adminFileId = body(upload(fixture, fixture.leader(), validSamples()[0])).path("id").asLong();
        assertThat(delete(adminFileId, fixture.admin(), 0).getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbcTemplate.queryForObject("select deleted_at is not null and deleted_by_user_id=? from cf_file_attachment where id=?",
            Boolean.class, fixture.admin().id(), adminFileId)).isTrue();
        assertThat(AttachmentTestStorage.blobCount()).isEqualTo(2);
    }

    @Test
    void reviewDeniesUploadAndDeleteWithoutCreatingOrRemovingBlobs() throws Exception {
        Fixture fixture = fixture();
        long id = body(upload(fixture, fixture.leader(), validSamples()[0])).path("id").asLong();
        int blobsBefore = AttachmentTestStorage.blobCount();
        tx.executeWithoutResult(status -> jdbc.update("update cf_project set status='REVIEW',version=version+1 where id=?", fixture.projectId()));

        assertThat(upload(fixture, fixture.leader(), validSamples()[0]).getResponse().getStatus()).isEqualTo(409);
        assertThat(delete(id, fixture.leader(), 0).getResponse().getStatus()).isEqualTo(409);
        assertThat(attachmentCount(fixture)).isEqualTo(1);
        assertThat(AttachmentTestStorage.blobCount()).isEqualTo(blobsBefore);
    }

    @Test
    void databaseRollbackRemovesOnlyTheNewOrphanBlob() throws Exception {
        Fixture fixture = fixture();
        long retainedId = body(upload(fixture, fixture.leader(), validSamples()[0])).path("id").asLong();
        int blobsBefore = AttachmentTestStorage.blobCount();
        tx.executeWithoutResult(status -> jdbcTemplate.execute("alter table cf_file_attachment add constraint ck_cf11_test_reject_file " +
            "check (original_filename <> 'db-fail.pdf')"));
        assertThat(jdbcTemplate.queryForObject("select exists(select 1 from pg_constraint where conname=? " +
            "and conrelid='cf_file_attachment'::regclass)", Boolean.class, "ck_cf11_test_reject_file")).isTrue();
        MvcResult failed;
        try {
            failed = upload(fixture, fixture.leader(), new FileSample("db-fail.pdf", "application/pdf", pdf(256)));
        } finally {
            tx.executeWithoutResult(status -> jdbcTemplate.execute("alter table cf_file_attachment drop constraint if exists ck_cf11_test_reject_file"));
        }
        assertThat(failed.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(failed).path("code").asString()).isEqualTo("state.conflict");
        assertThat(attachmentCount(fixture)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("select id from cf_file_attachment where id=? and deleted_at is null",
            Long.class, retainedId)).isEqualTo(retainedId);
        assertThat(AttachmentTestStorage.blobCount()).isEqualTo(blobsBefore);
    }

    @Test
    void downloadUsesSafeContentDispositionForUntrustedOriginalName() throws Exception {
        Fixture fixture = fixture();
        String untrusted = "../../bad\r\nname.pdf";
        long id = body(upload(fixture, fixture.leader(), new FileSample(untrusted, "application/pdf", pdf(256))))
            .path("id").asLong();
        var response = download(id, fixture.leader()).getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        String disposition = response.getHeader("Content-Disposition");
        assertThat(disposition).isNotNull();
        assertThat(disposition).doesNotContain("\r", "\n", "../", "\\");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }
}
