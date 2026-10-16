package com.campusflow.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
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

/** Committed SQL fixtures; each HTTP request runs through the actual session and DB policies. */
abstract class TaskTestSupport {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;

    record Session(long id, String token) { String bearer() { return "Bearer " + token; } }
    record Project(long id, long teamId, Session leader, Session member, Session outsider) {}

    Session session(String role) throws Exception {
        String email = "cf06-" + UUID.randomUUID() + "@example.test";
        long id = tx.execute(s -> {
            long created = jdbc.queryForObject(
                "insert into jhi_user(id,login,password_hash,first_name,last_name,email,activated,lang_key,created_by,created_date) " +
                    "values(nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id",
                Long.class, "cf06-" + UUID.randomUUID(), passwords.encode("cf06-password"), "Task", "Tester", email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", created, role);
            return created;
        });
        var response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", email, "password", "cf06-password"))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return new Session(id, json.readTree(response.getContentAsString()).path("token").asText());
    }

    Project project(String status) throws Exception {
        Session leader = session("ROLE_USER"), member = session("ROLE_USER"), outsider = session("ROLE_USER");
        long[] ids = tx.execute(s -> {
            long team = jdbc.queryForObject("insert into cf_team(name,description,created_by_user_id,updated_by_user_id) " +
                "values (?,'Task test',?,?) returning id", Long.class, "CF06 " + UUID.randomUUID(), leader.id(), leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", team, leader.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())", team, member.id());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())", team, outsider.id());
            long category = jdbc.queryForObject("insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id",
                Long.class, "CF06-"+UUID.randomUUID(), "CF06-"+UUID.randomUUID(), "CF06-"+UUID.randomUUID());
            long project = jdbc.queryForObject("insert into cf_project(team_id,category_id,title,description,status,start_date,deadline," +
                "submission_number,problem_flag,created_by_user_id,updated_by_user_id) values (?,?,'Task project','Description',?," +
                "'2026-10-01','2026-12-31',0,false,?,?) returning id", Long.class, team, category, status, leader.id(), leader.id());
            jdbc.update("insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())", project, member.id());
            return new long[]{project, team};
        });
        return new Project(ids[0], ids[1], leader, member, outsider);
    }

    long task(Project p, Session author, Session assignee, String status, String title) {
        return tx.execute(s -> jdbc.queryForObject("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline," +
            "created_by_user_id,updated_by_user_id) values (? ,?,'Description',?,?,'HIGH','2026-11-30',?,?) returning id",
            Long.class, p.id(), title, assignee.id(), status, author.id(), author.id()));
    }

    JsonNode body(org.springframework.mock.web.MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString());
    }
    Map<String,Object> draft(long projectId, long assigneeId) {
        return Map.of("projectId", projectId, "title", "Task title", "description", "Description",
            "assigneeId", assigneeId, "priority", "HIGH", "deadline", "2026-11-30");
    }
    Map<String,Object> update(long assigneeId, long version) {
        return Map.of("title", "Updated task", "description", "Description", "assigneeId", assigneeId,
            "priority", "HIGH", "deadline", "2026-11-30", "expectedVersion", version);
    }
    int count(String table, long taskId) {
        return jdbc.queryForObject("select count(*) from " + table + " where task_id=?", Integer.class, taskId);
    }
}
