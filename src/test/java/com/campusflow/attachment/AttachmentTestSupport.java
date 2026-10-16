package com.campusflow.attachment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.campusflow.IntegrationTest;
import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.project.FinalReviewService;
import com.campusflow.project.ProjectWriteGuard;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
abstract class AttachmentTestSupport {
    static final int MAX_BYTES = 20_971_520;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired TransactionTemplate tx;
    @Autowired FinalReviewService finalReview;
    @Autowired ProjectWriteGuard writes;

    record Session(long id, String token, GlobalRole role) {
        String bearer() { return "Bearer " + token; }
        Actor actor() { return new Actor(id, role, UUID.randomUUID()); }
    }

    record Fixture(long projectId, long teamId, long categoryId, Session leader, Session member,
                   Session unselected, Session outsider, Session mentor, Session replacement, Session admin) {}

    record FileSample(String filename, String mediaType, byte[] bytes) {}

    @DynamicPropertySource
    static void attachmentStorage(DynamicPropertyRegistry registry) {
        registry.add("campusflow.attachments.storage-directory", AttachmentTestStorage::directory);
    }

    @BeforeEach
    void clearTemporaryAttachmentStorage() throws IOException {
        AttachmentTestStorage.clear();
    }

    Fixture fixture() throws Exception {
        Session leader = session(GlobalRole.STUDENT);
        Session member = session(GlobalRole.STUDENT);
        Session unselected = session(GlobalRole.STUDENT);
        Session outsider = session(GlobalRole.STUDENT);
        Session mentor = session(GlobalRole.MENTOR);
        Session replacement = session(GlobalRole.MENTOR);
        Session admin = session(GlobalRole.ADMIN);
        long teamId = tx.execute(status -> {
            long created = jdbc.queryForObject(
                "insert into cf_team(name,description,created_by_user_id,updated_by_user_id) " +
                    "values (?,'Attachment fixture',?,?) returning id",
                Long.class, "CF11 " + UUID.randomUUID(), leader.id(), leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", created, leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())," +
                "(?,?,'MEMBER',now())", created, member.id(), created, unselected.id());
            return created;
        });
        long categoryId = tx.execute(status -> {
            String key = "CF11-" + UUID.randomUUID();
            return jdbc.queryForObject("insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id",
                Long.class, key + "-kk", key + "-ru", key + "-en");
        });
        long projectId = tx.execute(status -> jdbc.queryForObject(
            "insert into cf_project(team_id,category_id,mentor_id,title,description,status,start_date,deadline," +
                "submission_number,problem_flag,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?,?,'Description','IN_PROGRESS','2026-10-01','2026-12-31',0,false,?,?) returning id",
            Long.class, teamId, categoryId, mentor.id(), "CF11 project " + UUID.randomUUID(), leader.id(), leader.id()));
        tx.executeWithoutResult(status -> jdbc.update(
            "insert into cf_project_member(project_id,user_id,joined_at,created_by_user_id,updated_by_user_id) values (?,?,now(),?,?)",
            projectId, member.id(), leader.id(), leader.id()));
        return new Fixture(projectId, teamId, categoryId, leader, member, unselected, outsider, mentor, replacement, admin);
    }

    Session session(GlobalRole role) throws Exception {
        String password = "cf11-password";
        String email = "cf11-" + UUID.randomUUID() + "@example.test";
        String authority = role == GlobalRole.STUDENT ? "ROLE_USER" : "ROLE_" + role.name();
        long id = tx.execute(status -> {
            long created = jdbc.queryForObject("insert into jhi_user(id,login,password_hash,first_name,last_name,email," +
                "activated,lang_key,created_by,created_date) values(nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id",
                Long.class, "cf11-" + UUID.randomUUID(), passwords.encode(password), "Attachment", "Tester", email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", created, authority);
            return created;
        });
        var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("email", email, "password", password))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return new Session(id, json.readTree(response.getContentAsString()).path("token").asText(), role);
    }

    long task(Fixture fixture, String status) {
        return tx.execute(txStatus -> jdbc.queryForObject("insert into cf_task(project_id,title,description,assignee_id,status," +
            "priority,deadline,created_by_user_id,updated_by_user_id) values (?,'Attachment task','Description',?,?,'HIGH'," +
            "'2026-11-30',?,?) returning id", Long.class, fixture.projectId(), fixture.leader().id(), status,
            fixture.leader().id(), fixture.leader().id()));
    }

    long otherProjectTask(Fixture fixture) {
        long otherProjectId = tx.execute(status -> jdbc.queryForObject(
            "insert into cf_project(team_id,category_id,mentor_id,title,description,status,start_date,deadline," +
                "submission_number,problem_flag,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?,'Other project','Description','IN_PROGRESS','2026-10-01','2026-12-31',0,false,?,?) returning id",
            Long.class, fixture.teamId(), fixture.categoryId(), fixture.mentor().id(), fixture.leader().id(), fixture.leader().id()));
        return tx.execute(status -> jdbc.queryForObject("insert into cf_task(project_id,title,description,assignee_id,status," +
            "priority,deadline,created_by_user_id,updated_by_user_id) values (?,'Other task','Description',?,'TODO','HIGH'," +
            "'2026-11-30',?,?) returning id", Long.class, otherProjectId, fixture.leader().id(), fixture.leader().id(), fixture.leader().id()));
    }

    MvcResult upload(Fixture fixture, Session actor, FileSample sample) throws Exception {
        return upload(fixture.projectId(), null, actor, sample);
    }

    MvcResult upload(long projectId, Long taskId, Session actor, FileSample sample) throws Exception {
        var request = multipart("/api/attachments")
            .file(new MockMultipartFile("file", sample.filename(), sample.mediaType(), sample.bytes()))
            .param("projectId", Long.toString(projectId)).header("Authorization", actor.bearer());
        if (taskId != null) request.param("taskId", Long.toString(taskId));
        return mvc.perform(request).andReturn();
    }

    MvcResult list(Fixture fixture, Session actor, Long taskId) throws Exception {
        var request = get("/api/attachments").param("projectId", Long.toString(fixture.projectId()))
            .header("Authorization", actor.bearer());
        if (taskId != null) request.param("taskId", Long.toString(taskId));
        return mvc.perform(request).andReturn();
    }

    MvcResult download(long attachmentId, Session actor) throws Exception {
        return mvc.perform(get("/api/attachments/{id}/content", attachmentId).header("Authorization", actor.bearer())).andReturn();
    }

    MvcResult delete(long attachmentId, Session actor, long version) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/attachments/{id}", attachmentId)
            .param("expectedVersion", Long.toString(version)).header("Authorization", actor.bearer())).andReturn();
    }

    JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    long projectVersion(Fixture fixture) {
        return jdbc.queryForObject("select version from cf_project where id=?", Long.class, fixture.projectId());
    }

    int attachmentCount(Fixture fixture) {
        return jdbc.queryForObject("select count(*) from cf_file_attachment where project_id=? and deleted_at is null",
            Integer.class, fixture.projectId());
    }

    static FileSample[] validSamples() throws Exception {
        return new FileSample[] {
            new FileSample("report.pdf", "application/pdf", pdf(256)),
            new FileSample("report.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", docx()),
            new FileSample("slides.pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", pptx()),
            new FileSample("image.png", "image/png", image("png")),
            new FileSample("image.jpg", "image/jpeg", image("jpeg")),
            new FileSample("archive.zip", "application/zip", genericZip()),
        };
    }

    static byte[] pdf(int size) {
        byte[] start = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n".getBytes(StandardCharsets.US_ASCII);
        byte[] end = "\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
        if (size < start.length + end.length) throw new IllegalArgumentException("PDF fixture size too small");
        byte[] bytes = new byte[size];
        java.util.Arrays.fill(bytes, (byte) ' ');
        System.arraycopy(start, 0, bytes, 0, start.length);
        System.arraycopy(end, 0, bytes, bytes.length - end.length, end.length);
        return bytes;
    }

    private static byte[] image(String format) throws IOException {
        var bytes = new ByteArrayOutputStream();
        if (!ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), format, bytes))
            throw new IllegalStateException("Image writer unavailable for " + format);
        return bytes.toByteArray();
    }

    private static byte[] docx() throws IOException {
        return zip(Map.of(
            "[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>",
            "word/document.xml", "<?xml version=\"1.0\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body/></w:document>"));
    }

    private static byte[] pptx() throws IOException {
        return zip(Map.of(
            "[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/></Types>",
            "ppt/presentation.xml", "<?xml version=\"1.0\"?><p:presentation xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\"/>"));
    }

    private static byte[] genericZip() throws IOException {
        return zip(Map.of("README.txt", "A checked ZIP payload."));
    }

    private static byte[] zip(Map<String, String> entries) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
