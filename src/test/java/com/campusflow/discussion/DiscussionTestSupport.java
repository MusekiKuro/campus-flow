package com.campusflow.discussion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** PostgreSQL fixtures for comment, feedback, and problem-flag API tests. */
abstract class DiscussionTestSupport {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired TransactionTemplate tx;

    record Session(long id, String token, GlobalRole role) {
        String bearer() { return "Bearer " + token; }
        Actor actor() { return new Actor(id, role, UUID.randomUUID()); }
    }

    record Fixture(long id, long teamId, long categoryId, Session leader, Session member, Session outsider,
                   Session mentor, Session replacement, Session admin) {}

    Session session(GlobalRole role) throws Exception {
        String email = "cf10-" + UUID.randomUUID() + "@example.test";
        String authority = role == GlobalRole.STUDENT ? "ROLE_USER" : "ROLE_" + role.name();
        long id = tx.execute(s -> {
            long created = jdbc.queryForObject("insert into jhi_user(id,login,password_hash,first_name,last_name,email," +
                "activated,lang_key,created_by,created_date) values(nextval('sequence_generator'),?,?,?,?,?,true," +
                "'en','system',now()) returning id", Long.class, "cf10-" + UUID.randomUUID(),
                passwords.encode("cf10-password"), "Discussion", "Tester", email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", created, authority);
            return created;
        });
        var response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", email, "password", "cf10-password"))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return new Session(id, json.readTree(response.getContentAsString()).path("token").asText(), role);
    }

    Fixture fixture() throws Exception {
        Session leader = session(GlobalRole.STUDENT), member = session(GlobalRole.STUDENT),
            outsider = session(GlobalRole.STUDENT), mentor = session(GlobalRole.MENTOR),
            replacement = session(GlobalRole.MENTOR), admin = session(GlobalRole.ADMIN);
        long team = tx.execute(s -> {
            long created = jdbc.queryForObject("insert into cf_team(name,description,created_by_user_id,updated_by_user_id) " +
                "values (?,'Discussion fixture',?,?) returning id", Long.class, "CF10 " + UUID.randomUUID(), leader.id(), leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", created, leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())," +
                "(?,?,'MEMBER',now())", created, member.id(), created, outsider.id());
            return created;
        });
        String categoryName = "CF10-" + UUID.randomUUID();
        long category = tx.execute(s -> jdbc.queryForObject("insert into cf_category(name_kk,name_ru,name_en,active) " +
            "values (?,?,?,true) returning id", Long.class, categoryName + "-kk", categoryName + "-ru", categoryName + "-en"));
        long project = project(team, category, leader.id(), mentor.id(), "Discussion fixture");
        tx.executeWithoutResult(s -> jdbc.update("insert into cf_project_member(project_id,user_id,joined_at,created_by_user_id,updated_by_user_id) " +
            "values (?,?,now(),?,?)", project, member.id(), leader.id(), leader.id()));
        return new Fixture(project, team, category, leader, member, outsider, mentor, replacement, admin);
    }

    long additionalProject(Fixture f) {
        return project(f.teamId(), f.categoryId(), f.leader().id(), f.mentor().id(), "Second fixture");
    }

    private long project(long team, long category, long creator, long mentor, String label) {
        return tx.execute(s -> jdbc.queryForObject("insert into cf_project(team_id,category_id,mentor_id,title,description,status," +
            "start_date,deadline,submission_number,problem_flag,created_by_user_id,updated_by_user_id) " +
            "values (?,?,?,?,'Description','IN_PROGRESS','2026-10-01','2026-12-31',0,false,?,?) returning id",
            Long.class, team, category, mentor, label + " " + UUID.randomUUID(), creator, creator));
    }

    long task(Fixture f, String status) { return task(f.id(), f.leader().id(), status); }

    long task(long projectId, long creator, String status) {
        return tx.execute(s -> jdbc.queryForObject("insert into cf_task(project_id,title,description,assignee_id,status,priority," +
            "deadline,created_by_user_id,updated_by_user_id) values (?,'Context task','Description',?,?,'HIGH'," +
            "'2026-11-30',?,?) returning id", Long.class, projectId, creator, status, creator, creator));
    }

    long version(Fixture f) {
        return jdbc.queryForObject("select version from cf_project where id=?", Long.class, f.id());
    }

    JsonNode body(org.springframework.mock.web.MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString());
    }

    Map<String, Object> comment(long projectId, String text, long expectedVersion) {
        return Map.of("projectId", projectId, "text", text, "expectedVersion", expectedVersion);
    }

    Map<String, Object> taskComment(long projectId, long taskId, String text, long expectedVersion) {
        return Map.of("projectId", projectId, "taskId", taskId, "text", text, "expectedVersion", expectedVersion);
    }

    void submitForFinalReview(Fixture f) throws Exception {
        task(f, "DONE");
        var response = mvc.perform(post("/api/projects/{id}/final-review/submit", f.id())
            .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", version(f)))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    void complete(Fixture f) throws Exception {
        submitForFinalReview(f);
        var response = mvc.perform(post("/api/projects/{id}/final-review/accept", f.id())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("ideaScore", 13, "implementationScore", 27, "taskScore", 18,
                "technicalScore", 17, "presentationScore", 14, "feedback", "Final assessment", "expectedVersion", version(f)))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
    }
}
