package com.campusflow.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import java.time.LocalDate;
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

/** Committed fixtures; final-review requests use real JWT/HTTP and PostgreSQL. */
abstract class FinalReviewTestSupport {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;
    @Autowired ProjectService projects;
    @Autowired ProjectMembershipService memberships;
    @Autowired InitialReviewService initial;

    record Session(long id, String token, GlobalRole role) {
        String bearer() { return "Bearer " + token; }
        Actor actor() { return ProjectTestSupport.actor(id, role); }
    }
    record Fixture(long id, long teamId, long categoryId, Session leader, Session member, Session outsider,
                   Session mentor, Session admin) {}

    Session session(GlobalRole role) throws Exception {
        String email = "cf09-" + UUID.randomUUID() + "@example.test";
        String authority = role == GlobalRole.STUDENT ? "ROLE_USER" : "ROLE_" + role.name();
        long id = tx.execute(s -> {
            long created = jdbc.queryForObject("insert into jhi_user(id,login,password_hash,first_name,last_name,email," +
                "activated,lang_key,created_by,created_date) values(nextval('sequence_generator'),?,?,?,?,?,true," +
                "'en','system',now()) returning id", Long.class, "cf09-" + UUID.randomUUID(),
                passwords.encode("cf09-password"), "Final", "Reviewer", email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", created, authority);
            return created;
        });
        var response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", email, "password", "cf09-password"))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return new Session(id, json.readTree(response.getContentAsString()).path("token").asText(), role);
    }

    Fixture startedProject(boolean selectMember) throws Exception {
        Session leader = session(GlobalRole.STUDENT), member = session(GlobalRole.STUDENT),
            outsider = session(GlobalRole.STUDENT), mentor = session(GlobalRole.MENTOR), admin = session(GlobalRole.ADMIN);
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader.id()));
        tx.executeWithoutResult(s -> {
            ProjectTestSupport.teamMember(jdbc, team, member.id());
            ProjectTestSupport.teamMember(jdbc, team, outsider.id());
        });
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var p = projects.create(leader.actor(), new ProjectDraft("Final review", "Description", team, category,
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 31)));
        if (selectMember) {
            memberships.addMember(leader.actor(), p.id(), member.id(), p.version());
            p = projects.get(leader.actor(), p.id());
        }
        p = initial.assignMentor(admin.actor(), p.id(), new MentorAssignmentRequest(mentor.id(), p.version()));
        p = initial.transition(leader.actor(), p.id(), InitialAction.SUBMIT, p.version(), null);
        p = initial.transition(mentor.actor(), p.id(), InitialAction.APPROVE, p.version(), null);
        p = initial.transition(leader.actor(), p.id(), InitialAction.START, p.version(), null);
        return new Fixture(p.id(), team, category, leader, member, outsider, mentor, admin);
    }

    long task(Fixture f, String status) {
        return tx.execute(s -> jdbc.queryForObject("insert into cf_task(project_id,title,description,assignee_id," +
            "status,priority,deadline,created_by_user_id,updated_by_user_id) values (?,'Finish','Description',?,?,'HIGH'," +
            "'2026-11-30',?,?) returning id", Long.class, f.id(), f.leader().id(), status,
            f.leader().id(), f.leader().id()));
    }

    long milestone(Fixture f, String status) {
        return tx.execute(s -> jdbc.queryForObject("insert into cf_milestone(project_id,title,description," +
            "deadline,status,created_by_user_id,updated_by_user_id) values (?,'Stage','Description','2026-11-30',?," +
            "?,?) returning id", Long.class, f.id(), status, f.leader().id(), f.leader().id()));
    }

    long version(Fixture f) { return projects.get(f.leader().actor(), f.id()).version(); }
    JsonNode body(org.springframework.mock.web.MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString());
    }
    Map<String, Object> rubric(long version) {
        return Map.of("ideaScore", 13, "implementationScore", 27, "taskScore", 18,
            "technicalScore", 17, "presentationScore", 14, "feedback", "Detailed assessment", "expectedVersion", version);
    }
    int count(String table, long id) {
        return jdbc.queryForObject("select count(*) from " + table + " where project_id=?", Integer.class, id);
    }
}
