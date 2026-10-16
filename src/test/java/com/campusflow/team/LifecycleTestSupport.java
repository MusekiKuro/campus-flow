package com.campusflow.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Committed fixtures; every lifecycle mutation is exercised through HTTP. */
abstract class LifecycleTestSupport {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;

    record Session(long id, String token) { String bearer() { return "Bearer " + token; } }
    record Team(long id, Session leader, Session member, Session successor, Session admin, Session mentor) {}

    Session session(String role) throws Exception {
        String email = "cf08-" + UUID.randomUUID() + "@example.test";
        long id = tx.execute(s -> {
            long userId = jdbc.queryForObject(
                "insert into jhi_user(id,login,password_hash,first_name,last_name,email,activated,lang_key,created_by,created_date) " +
                    "values(nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id",
                Long.class, "cf08-" + UUID.randomUUID(), passwords.encode("cf08-password"), "Lifecycle", "Tester", email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", userId, role);
            return userId;
        });
        var response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", email, "password", "cf08-password"))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return new Session(id, body(response).path("token").asText());
    }

    Team team(boolean extraMembers) throws Exception {
        Session leader = session("ROLE_USER"), member = session("ROLE_USER"), successor = session("ROLE_USER");
        Session admin = session("ROLE_ADMIN"), mentor = session("ROLE_MENTOR");
        long id = tx.execute(s -> {
            long teamId = jdbc.queryForObject("insert into cf_team(name,description,created_by_user_id,updated_by_user_id) " +
                "values (?,'Lifecycle fixture',?,?) returning id", Long.class,
                "CF08 " + UUID.randomUUID(), leader.id(), leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at,created_by_user_id) " +
                "values (?,?,'LEADER',now(),?)", teamId, leader.id(), leader.id());
            if (extraMembers) {
                for (Session user : new Session[] {member, successor}) {
                    jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at,created_by_user_id) " +
                        "values (?,?,'MEMBER',now(),?)", teamId, user.id(), leader.id());
                }
            }
            return teamId;
        });
        return new Team(id, leader, member, successor, admin, mentor);
    }

    long project(Team team, String status, boolean includeMember, boolean mentorAssigned) {
        return tx.execute(s -> {
            String categoryName = "CF08-" + UUID.randomUUID();
            long category = jdbc.queryForObject("insert into cf_category(name_kk,name_ru,name_en,active) " +
                "values (?,?,?,true) returning id", Long.class, categoryName, categoryName, categoryName);
            long id = jdbc.queryForObject("insert into cf_project(team_id,category_id,mentor_id,title,description,status," +
                "start_date,deadline,submission_number,problem_flag,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?,'Lifecycle project','Description',?,'2026-10-01','2026-12-31',?,false,?,?) returning id",
                Long.class, team.id(), category, mentorAssigned ? team.mentor().id() : null, status,
                status.equals("COMPLETED") ? 1 : 0,
                team.leader().id(), team.leader().id());
            if (includeMember) jdbc.update("insert into cf_project_member(project_id,user_id,joined_at,created_by_user_id) " +
                "values (?,?,now(),?)", id, team.member().id(), team.leader().id());
            return id;
        });
    }

    long task(long projectId, Session assignee, String status) {
        return tx.execute(s -> jdbc.queryForObject("insert into cf_task(project_id,title,description,assignee_id,status,priority," +
            "deadline,created_by_user_id,updated_by_user_id) values (?,'Departure task','Description',?,?,'HIGH'," +
            "'2026-11-30',?,?) returning id", Long.class, projectId, assignee.id(), status, assignee.id(), assignee.id()));
    }

    int leaveProject(Session actor, long projectId, long userId, long version) throws Exception {
        return mvc.perform(delete("/api/projects/{projectId}/members/{userId}", projectId, userId)
            .param("expectedVersion", Long.toString(version)).header("Authorization", actor.bearer()))
            .andReturn().getResponse().getStatus();
    }

    int leaveTeam(Session actor, long teamId, long userId, long version) throws Exception {
        return mvc.perform(delete("/api/teams/{teamId}/members/{userId}", teamId, userId)
            .param("expectedVersion", Long.toString(version)).header("Authorization", actor.bearer()))
            .andReturn().getResponse().getStatus();
    }

    MockHttpServletResponse transfer(Session actor, long teamId, long successorId, long version) throws Exception {
        return mvc.perform(post("/api/teams/{teamId}/transfer-leadership", teamId)
            .header("Authorization", actor.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("successorId", successorId, "expectedVersion", version))))
            .andReturn().getResponse();
    }

    MockHttpServletResponse closeTeam(Session actor, long teamId, long version) throws Exception {
        return mvc.perform(post("/api/admin/teams/{teamId}/close", teamId)
            .header("Authorization", actor.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", version))))
            .andReturn().getResponse();
    }

    int addMember(Session actor, long projectId, long userId, long version) throws Exception {
        return mvc.perform(post("/api/projects/{projectId}/members", projectId).header("Authorization", actor.bearer())
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("userId", userId, "expectedVersion", version))))
            .andReturn().getResponse().getStatus();
    }

    int assign(Session actor, long taskId, long assigneeId, long version) throws Exception {
        return mvc.perform(put("/api/tasks/{taskId}/assignee", taskId).header("Authorization", actor.bearer())
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("assigneeId", assigneeId, "expectedVersion", version))))
            .andReturn().getResponse().getStatus();
    }

    int getProject(Session actor, long projectId) throws Exception {
        return mvc.perform(get("/api/projects/{id}", projectId).header("Authorization", actor.bearer()))
            .andReturn().getResponse().getStatus();
    }

    long version(String table, long id) {
        return jdbc.queryForObject("select version from " + table + " where id=?", Long.class, id);
    }

    int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }

    JsonNode body(MockHttpServletResponse response) throws Exception { return json.readTree(response.getContentAsString()); }
}
