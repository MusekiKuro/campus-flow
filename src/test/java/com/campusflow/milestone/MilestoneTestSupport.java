package com.campusflow.milestone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Committed, per-test fixtures; no shared demo rows are changed. */
final class MilestoneTestSupport {
    record Session(long id, String token) { String authorization() { return "Bearer " + token; } }
    record Project(long id, long teamId, long categoryId, long leaderId, long mentorId) {}

    private final MockMvc mvc;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final PasswordEncoder passwords;

    MilestoneTestSupport(MockMvc mvc, ObjectMapper json, JdbcTemplate jdbc, TransactionTemplate tx,
                         PasswordEncoder passwords) {
        this.mvc = mvc; this.json = json; this.jdbc = jdbc; this.tx = tx; this.passwords = passwords;
    }

    Session session(String authority) throws Exception {
        String email = "cf07-" + UUID.randomUUID() + "@example.test";
        long id = tx.execute(s -> {
            long value = jdbc.queryForObject("insert into jhi_user(id,login,password_hash,first_name,last_name,email,activated,lang_key,created_by,created_date) " +
                    "values(nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id", Long.class,
                "cf07-" + UUID.randomUUID(), passwords.encode("cf07-password"), "Stage", "Tester", email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", value, authority);
            return value;
        });
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", email, "password", "cf07-password"))))
            .andReturn().getResponse();
        assertThat(login.getStatus()).isEqualTo(200);
        return new Session(id, json.readTree(login.getContentAsString()).path("token").asText());
    }

    Project project(Session leader, Session mentor, String status, String deadline) {
        return tx.execute(s -> {
            long team = jdbc.queryForObject("insert into cf_team(name,description,created_by_user_id,updated_by_user_id) " +
                "values(?,'Stage fixtures',?,?) returning id", Long.class, "CF07 " + UUID.randomUUID(), leader.id(), leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", team, leader.id());
            String name = "CF07-" + UUID.randomUUID();
            long category = jdbc.queryForObject("insert into cf_category(name_kk,name_ru,name_en,active) " +
                "values (?,?,?,true) returning id", Long.class, name + "-kk", name + "-ru", name + "-en");
            long project = jdbc.queryForObject("insert into cf_project(team_id,category_id,mentor_id,title,description,status," +
                "start_date,deadline,submission_number,problem_flag,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?,'Stage project','Description',?,'2026-01-01',?::date,0,false,?,?) returning id",
                Long.class, team, category, mentor == null ? null : mentor.id(), status, deadline, leader.id(), leader.id());
            return new Project(project, team, category, leader.id(), mentor == null ? 0 : mentor.id());
        });
    }

    void member(Project project, Session member, boolean projectMember) {
        tx.executeWithoutResult(s -> {
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())",
                project.teamId(), member.id());
            if (projectMember) jdbc.update("insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                project.id(), member.id());
        });
    }

    JsonNode body(org.springframework.mock.web.MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString());
    }
}
