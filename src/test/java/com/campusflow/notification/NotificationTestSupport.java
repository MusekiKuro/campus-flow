package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import com.campusflow.domain.enumeration.GlobalRole;
import java.util.Map;
import java.util.UUID;
import java.lang.reflect.InvocationTargetException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@TestPropertySource(properties = { "campusflow.notifications.poll-interval-ms=3600000", "spring.datasource.hikari.maximum-pool-size=2" })
abstract class NotificationTestSupport {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired TransactionTemplate tx;
    @Autowired ApplicationContext context;

    record Session(long id, String token, GlobalRole role) {
        String bearer() { return "Bearer " + token; }
    }

    record Fixture(long projectId, long teamId, long categoryId, Session leader, Session member,
                   Session unselected, Session outsider, Session mentor, Session replacement, Session admin) {}

    Fixture fixture(String status) throws Exception {
        Session leader = session(GlobalRole.STUDENT);
        Session member = session(GlobalRole.STUDENT);
        Session unselected = session(GlobalRole.STUDENT);
        Session outsider = session(GlobalRole.STUDENT);
        Session mentor = session(GlobalRole.MENTOR);
        Session replacement = session(GlobalRole.MENTOR);
        Session admin = session(GlobalRole.ADMIN);
        long teamId = tx.execute(s -> {
            long id = jdbc.queryForObject("insert into cf_team(name,description,created_by_user_id,updated_by_user_id) " +
                "values (?,'Notification fixture',?,?) returning id", Long.class, "CF12 " + UUID.randomUUID(), leader.id(), leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", id, leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())," +
                "(?,?,'MEMBER',now())", id, member.id(), id, unselected.id());
            return id;
        });
        String categoryKey = "CF12-" + UUID.randomUUID();
        long categoryId = tx.execute(s -> jdbc.queryForObject(
            "insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id",
            Long.class, categoryKey + "-kk", categoryKey + "-ru", categoryKey + "-en"));
        long projectId = tx.execute(s -> jdbc.queryForObject(
            "insert into cf_project(team_id,category_id,mentor_id,title,description,status,start_date,deadline," +
                "submission_number,problem_flag,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?,?,'Private project description',?,'2026-10-01','2026-12-31',0,false,?,?) returning id",
            Long.class, teamId, categoryId, mentor.id(), "CF12 project " + UUID.randomUUID(), status, leader.id(), leader.id()));
        tx.executeWithoutResult(s -> jdbc.update(
            "insert into cf_project_member(project_id,user_id,joined_at,created_by_user_id,updated_by_user_id) " +
                "values (?,?,now(),?,?)", projectId, member.id(), leader.id(), leader.id()));
        return new Fixture(projectId, teamId, categoryId, leader, member, unselected, outsider, mentor, replacement, admin);
    }

    Fixture secondProject(Fixture existing, String status) {
        String title = "CF12 second " + UUID.randomUUID();
        long projectId = tx.execute(s -> jdbc.queryForObject(
            "insert into cf_project(team_id,category_id,mentor_id,title,description,status,start_date,deadline," +
                "submission_number,problem_flag,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?,?,'Private project description',?,'2026-10-01','2026-12-31',0,false,?,?) returning id",
            Long.class, existing.teamId(), existing.categoryId(), existing.mentor().id(), title, status,
            existing.leader().id(), existing.leader().id()));
        tx.executeWithoutResult(s -> jdbc.update(
            "insert into cf_project_member(project_id,user_id,joined_at,created_by_user_id,updated_by_user_id) " +
                "values (?,?,now(),?,?)", projectId, existing.member().id(), existing.leader().id(), existing.leader().id()));
        return new Fixture(projectId, existing.teamId(), existing.categoryId(), existing.leader(), existing.member(),
            existing.unselected(), existing.outsider(), existing.mentor(), existing.replacement(), existing.admin());
    }

    Session session(GlobalRole role) throws Exception {
        String password = "cf12-password";
        String email = "cf12-" + UUID.randomUUID() + "@example.test";
        String authority = role == GlobalRole.STUDENT ? "ROLE_USER" : "ROLE_" + role.name();
        long id = tx.execute(s -> {
            long userId = jdbc.queryForObject("insert into jhi_user(id,login,password_hash,first_name,last_name,email," +
                "activated,lang_key,created_by,created_date) values(nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id",
                Long.class, "cf12-" + UUID.randomUUID(), passwords.encode(password), "Notice", "Recipient", email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", userId, authority);
            return userId;
        });
        var response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", email, "password", password)))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return new Session(id, json.readTree(response.getContentAsString()).path("token").asText(), role);
    }

    MvcResult list(Session recipient, int page, int size, boolean unreadOnly) throws Exception {
        return mvc.perform(get("/api/notifications").param("page", Integer.toString(page))
            .param("size", Integer.toString(size)).param("unreadOnly", Boolean.toString(unreadOnly))
            .header("Authorization", recipient.bearer())).andReturn();
    }

    MvcResult read(Session recipient, long notificationId, long expectedVersion) throws Exception {
        return mvc.perform(post("/api/notifications/{id}/read", notificationId)
            .header("Authorization", recipient.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", expectedVersion)))).andReturn();
    }

    JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    long version(long projectId) {
        return jdbc.queryForObject("select version from cf_project where id=?", Long.class, projectId);
    }

    int pollWorker() {
        assertThat(context.containsBean("notificationWorker")).as("the bounded committed-event worker is wired").isTrue();
        try {
            Object result = context.getBean("notificationWorker").getClass().getMethod("poll").invoke(context.getBean("notificationWorker"));
            return result == null ? 0 : ((Number) result).intValue();
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) throw runtimeException;
            if (cause instanceof Error error) throw error;
            throw new AssertionError("Notification worker failed", cause);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Could not invoke the notification worker", exception);
        }
    }

    void submit(Fixture f) throws Exception {
        var response = mvc.perform(post("/api/projects/{id}/actions/submit", f.projectId())
            .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", version(f.projectId()))))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    void assignMentor(Fixture f, Session candidate) throws Exception {
        var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                "/api/projects/{id}/mentor", f.projectId())
            .header("Authorization", f.admin().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("mentorId", candidate.id(), "expectedVersion", version(f.projectId())))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    MvcResult approve(Fixture f) throws Exception {
        var response = mvc.perform(post("/api/projects/{id}/actions/approve", f.projectId())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", version(f.projectId()))))).andReturn();
        assertThat(response.getResponse().getStatus()).isEqualTo(200);
        return response;
    }

    MvcResult reject(Fixture f, String reason) throws Exception {
        var response = mvc.perform(post("/api/projects/{id}/actions/reject", f.projectId())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", version(f.projectId()), "reason", reason)))).andReturn();
        assertThat(response.getResponse().getStatus()).isEqualTo(200);
        return response;
    }

    long createTask(Fixture f, Session assignee) throws Exception {
        var response = mvc.perform(post("/api/tasks").header("Authorization", f.leader().bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "projectId", f.projectId(), "title", "Confidential task", "description", "Private task description",
                "assigneeId", assignee.id(), "priority", "HIGH", "deadline", "2026-11-30")))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        return json.readTree(response.getContentAsString()).path("id").asLong();
    }

    void feedback(Fixture f, String text) throws Exception {
        var response = mvc.perform(post("/api/projects/{id}/feedback", f.projectId())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("text", text)))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
    }

    void accept(Fixture f, int score) throws Exception {
        var response = mvc.perform(post("/api/projects/{id}/final-review/accept", f.projectId())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("ideaScore", 13, "implementationScore", 27, "taskScore", 18,
                "technicalScore", 17, "presentationScore", 14, "feedback", "Private evaluation text",
                "expectedVersion", version(f.projectId()))))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(json.readTree(response.getContentAsString()).path("totalScore").asInt()).isEqualTo(score);
    }

    int notificationCount(long recipientId) {
        return jdbc.queryForObject("select count(*) from cf_notification where recipient_id=?", Integer.class, recipientId);
    }
}
