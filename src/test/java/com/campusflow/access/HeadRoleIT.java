package com.campusflow.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.campusflow.IntegrationTest;
import com.campusflow.shared.DeadlinePolicy;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** HEAD-01: the head of department reads the whole department but can never change anything. */
@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class HeadRoleIT {

    private static final String PASSWORD = "cf-head-role-password";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    PasswordEncoder passwords;

    private record Graph(User head, User admin, User mentor, User leader, long teamId, long categoryId, long projectId) {}

    private Graph graph() throws Exception {
        User head = session("ROLE_HEAD");
        User admin = session("ROLE_ADMIN");
        User mentor = session("ROLE_MENTOR");
        User leader = session("ROLE_USER");
        long team = tx.execute(s -> {
            long id = jdbc.queryForObject(
                "insert into cf_team(name, description, created_by_user_id, updated_by_user_id) values (?, 'Head team', ?, ?) returning id",
                Long.class,
                "Team " + UUID.randomUUID(),
                leader.id(),
                leader.id()
            );
            jdbc.update("insert into cf_team_member(team_id, user_id, role, joined_at) values (?, ?, 'LEADER', now())", id, leader.id());
            return id;
        });
        long category = tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_category(name_kk, name_ru, name_en, active) values (?, ?, ?, true) returning id",
                Long.class,
                "Hd-" + UUID.randomUUID(),
                "Гл-" + UUID.randomUUID(),
                "Hd-" + UUID.randomUUID()
            )
        );
        LocalDate deadline = LocalDate.now(DeadlinePolicy.ALMATY).plusDays(30);
        long project = tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_project(team_id, category_id, mentor_id, title, description, status, start_date, deadline, " +
                    "submission_number, problem_flag, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, ?, ?, 'Desc', 'IN_PROGRESS', ?, ?, 1, false, ?, ?) returning id",
                Long.class,
                team,
                category,
                mentor.id(),
                "Head project " + UUID.randomUUID(),
                deadline.minusDays(60),
                deadline,
                leader.id(),
                leader.id()
            )
        );
        return new Graph(head, admin, mentor, leader, team, category, project);
    }

    private int status(MockHttpServletRequestBuilder request, User user) throws Exception {
        return mvc.perform(request.header("Authorization", user.bearer())).andReturn().getResponse().getStatus();
    }

    @Test
    void headReadsDepartmentData() throws Exception {
        Graph g = graph();
        String project = "/api/projects/" + g.projectId();

        assertThat(status(get("/api/admin/analytics/mentors"), g.head())).isEqualTo(200);
        assertThat(status(get("/api/admin/analytics/mentors.csv"), g.head())).isEqualTo(200);
        assertThat(status(get("/api/admin/analytics/mentors.pdf"), g.head())).isEqualTo(200);
        assertThat(status(get("/api/admin/exports/grades.csv"), g.head())).isEqualTo(200);
        assertThat(status(get("/api/projects"), g.head())).isEqualTo(200);
        assertThat(status(get(project), g.head())).isEqualTo(200);
        assertThat(status(get(project + "/summary"), g.head())).isEqualTo(200);
        assertThat(status(get(project + "/history"), g.head())).isEqualTo(200);
        assertThat(status(get(project + "/members"), g.head())).isEqualTo(200);
        // No evaluation exists yet: HEAD must get exactly what ADMIN gets (404), not 403.
        assertThat(status(get(project + "/evaluation"), g.head()))
            .isEqualTo(status(get(project + "/evaluation"), g.admin()))
            .isEqualTo(404);
        assertThat(status(get(project + "/readiness"), g.head())).isEqualTo(200);
        assertThat(status(get(project + "/defense-sheet"), g.head())).isEqualTo(200);
        assertThat(status(get(project + "/analytics/contributions"), g.head())).isEqualTo(200);
        assertThat(status(get("/api/tasks").param("projectId", String.valueOf(g.projectId())), g.head())).isEqualTo(200);
        assertThat(status(get("/api/milestones").param("projectId", String.valueOf(g.projectId())), g.head())).isEqualTo(200);
        assertThat(status(get("/api/teams/" + g.teamId() + "/members"), g.head())).isEqualTo(200);
        assertThat(
            status(
                get("/api/calendar/events")
                    .param("from", LocalDate.now(DeadlinePolicy.ALMATY).toString())
                    .param("to", LocalDate.now(DeadlinePolicy.ALMATY).plusDays(60).toString()),
                g.head()
            )
        ).isEqualTo(200);

        var list = mvc.perform(get("/api/projects").header("Authorization", g.head().bearer())).andReturn().getResponse();
        assertThat(list.getContentAsString()).contains("\"id\":" + g.projectId());

        var dashboard = mvc.perform(get("/api/dashboard").header("Authorization", g.head().bearer())).andReturn().getResponse();
        assertThat(dashboard.getStatus()).isEqualTo(200);
        JsonNode body = json.readTree(dashboard.getContentAsString());
        assertThat(body.path("role").asString()).isEqualTo("HEAD");
        assertThat(body.path("projectCounts").path("IN_PROGRESS").asInt()).isGreaterThanOrEqualTo(1);

        var account = mvc.perform(get("/api/account").header("Authorization", g.head().bearer())).andReturn().getResponse();
        assertThat(json.readTree(account.getContentAsString()).path("role").asString()).isEqualTo("HEAD");
    }

    @Test
    void headPicksAMentorForMentorAnalytics() throws Exception {
        Graph g = graph();
        String mentorId = String.valueOf(g.mentor().id());
        for (String path : List.of("overview", "velocity", "evaluations")) {
            String url = "/api/mentor/analytics/" + path;
            assertThat(status(get(url).param("mentorId", mentorId), g.head()))
                .as(path)
                .isEqualTo(200);
            assertThat(status(get(url), g.head()))
                .as(path + " without mentor")
                .isEqualTo(400);
            assertThat(status(get(url).param("mentorId", String.valueOf(g.leader().id())), g.head()))
                .as(path + " not a mentor")
                .isEqualTo(404);
            assertThat(status(get(url).param("mentorId", mentorId), g.leader()))
                .as(path + " student")
                .isEqualTo(403);
            assertThat(status(get(url).param("mentorId", mentorId), g.admin()))
                .as(path + " admin")
                .isEqualTo(403);
            assertThat(status(get(url), g.mentor()))
                .as(path + " mentor own data")
                .isEqualTo(200);
            assertThat(status(get(url).param("mentorId", String.valueOf(g.head().id())), g.mentor()))
                .as(path + " mentor of another")
                .isEqualTo(403);
        }
        assertThat(status(get("/api/mentor/exports/grades.csv"), g.head())).isEqualTo(403);
        // the mentor analytics CSV follows the same subject rule as the JSON reads
        String analyticsCsv = "/api/mentor/exports/analytics.csv";
        assertThat(status(get(analyticsCsv).param("mentorId", mentorId), g.head())).isEqualTo(200);
        assertThat(status(get(analyticsCsv), g.head())).isEqualTo(400);
        assertThat(status(get(analyticsCsv), g.mentor())).isEqualTo(200);
        assertThat(status(get(analyticsCsv).param("mentorId", mentorId), g.admin())).isEqualTo(403);
    }

    @Test
    void headDoesNotSeeDiscussionFilesOrAssistant() throws Exception {
        Graph g = graph();
        String id = String.valueOf(g.projectId());
        assertThat(status(get("/api/comments").param("projectId", id), g.head())).isEqualTo(403);
        assertThat(status(get("/api/attachments").param("projectId", id), g.head())).isEqualTo(403);
        assertThat(status(get("/api/projects/" + id + "/feedback"), g.head())).isEqualTo(403);
        assertThat(status(get("/api/projects/" + id + "/assistant/status"), g.head())).isEqualTo(403);
        // the working group and the administrator keep their access
        assertThat(status(get("/api/comments").param("projectId", id), g.leader())).isEqualTo(200);
        assertThat(status(get("/api/comments").param("projectId", id), g.admin())).isEqualTo(200);
    }

    @Test
    void headCannotUseAdministration() throws Exception {
        Graph g = graph();
        assertThat(status(get("/api/admin/users"), g.head())).isEqualTo(403);
        assertThat(status(get("/api/admin/invitations"), g.head())).isEqualTo(403);
        assertThat(status(get("/api/admin/teams"), g.head())).isEqualTo(403);
        assertThat(status(get("/api/authorities"), g.head())).isEqualTo(403);
    }

    @Test
    void analyticsPrefixIsOpenToDepartmentViewersOnly() throws Exception {
        Graph g = graph();
        // An endpoint that does not exist yet: the URL rule alone must let HEAD and ADMIN through to a 404
        // while every other role is stopped with 403 before routing.
        String future = "/api/admin/analytics/some-future-report";
        assertThat(status(get(future), g.head())).isEqualTo(404);
        assertThat(status(get(future), g.admin())).isEqualTo(404);
        assertThat(status(get(future), g.mentor())).isEqualTo(403);
        assertThat(status(get(future), g.leader())).isEqualTo(403);
        assertThat(mvc.perform(get(future)).andReturn().getResponse().getStatus()).isEqualTo(401);
        // only reads: writes below the prefix stay administrator-only
        assertThat(status(post(future).contentType(MediaType.APPLICATION_JSON).content("{}"), g.head())).isEqualTo(403);
    }

    @Test
    void headCannotChangeAnything() throws Exception {
        Graph g = graph();
        String p = "/api/projects/" + g.projectId();
        String body = "{}";
        List<Map.Entry<HttpMethod, String>> writes = List.of(
            Map.entry(HttpMethod.POST, "/api/projects"),
            Map.entry(HttpMethod.PUT, p),
            Map.entry(HttpMethod.DELETE, p),
            Map.entry(HttpMethod.POST, p + "/actions/approve"),
            Map.entry(HttpMethod.POST, p + "/actions/submit"),
            Map.entry(HttpMethod.PUT, p + "/mentor"),
            Map.entry(HttpMethod.POST, p + "/members"),
            Map.entry(HttpMethod.PUT, p + "/problem-flag"),
            Map.entry(HttpMethod.POST, p + "/final-review/accept"),
            Map.entry(HttpMethod.POST, p + "/final-review/return"),
            Map.entry(HttpMethod.POST, p + "/feedback"),
            Map.entry(HttpMethod.POST, p + "/showcase/publish"),
            Map.entry(HttpMethod.POST, p + "/showcase/recommend"),
            Map.entry(HttpMethod.POST, p + "/assistant/chat"),
            Map.entry(HttpMethod.POST, p + "/milestones/apply-template"),
            Map.entry(HttpMethod.POST, "/api/tasks"),
            Map.entry(HttpMethod.PUT, "/api/tasks/1"),
            Map.entry(HttpMethod.DELETE, "/api/tasks/1"),
            Map.entry(HttpMethod.POST, "/api/tasks/1/actions/approve"),
            Map.entry(HttpMethod.POST, "/api/milestones"),
            Map.entry(HttpMethod.POST, "/api/milestones/1/actions/complete"),
            Map.entry(HttpMethod.POST, "/api/comments"),
            Map.entry(HttpMethod.DELETE, "/api/comments/1"),
            Map.entry(HttpMethod.DELETE, "/api/attachments/1"),
            Map.entry(HttpMethod.POST, "/api/teams"),
            Map.entry(HttpMethod.PUT, "/api/teams/" + g.teamId()),
            Map.entry(HttpMethod.POST, "/api/teams/" + g.teamId() + "/transfer-leadership"),
            Map.entry(HttpMethod.POST, "/api/admin/teams/" + g.teamId() + "/close"),
            Map.entry(HttpMethod.POST, "/api/membership-requests/1/decision"),
            Map.entry(HttpMethod.POST, "/api/admin/users"),
            Map.entry(HttpMethod.PUT, "/api/admin/users/" + g.leader().id()),
            Map.entry(HttpMethod.DELETE, "/api/admin/users/" + g.leader().id()),
            Map.entry(HttpMethod.POST, "/api/admin/invitations"),
            Map.entry(HttpMethod.POST, "/api/admin/invitations/1/revoke"),
            Map.entry(HttpMethod.POST, "/api/categories"),
            Map.entry(HttpMethod.PUT, "/api/categories/" + g.categoryId()),
            Map.entry(HttpMethod.DELETE, "/api/categories/" + g.categoryId()),
            Map.entry(HttpMethod.POST, "/api/milestone-templates"),
            Map.entry(HttpMethod.PUT, "/api/milestone-templates/1"),
            Map.entry(HttpMethod.DELETE, "/api/milestone-templates/1"),
            Map.entry(HttpMethod.POST, "/api/consultation-slots"),
            Map.entry(HttpMethod.POST, "/api/consultation-slots/1/actions/book"),
            Map.entry(HttpMethod.POST, "/api/consultation-slots/1/actions/cancel")
        );
        for (var write : writes) {
            MockHttpServletRequestBuilder request = switch (write.getKey().name()) {
                case "POST" -> post(write.getValue());
                case "PUT" -> put(write.getValue());
                case "DELETE" -> delete(write.getValue());
                default -> patch(write.getValue());
            };
            assertThat(status(request.contentType(MediaType.APPLICATION_JSON).content(body), g.head()))
                .as(write.getKey() + " " + write.getValue())
                .isEqualTo(403);
        }
        assertThat(status(patch(p).contentType(MediaType.APPLICATION_JSON).content(body), g.head()))
            .as("PATCH")
            .isEqualTo(403);

        // nothing changed
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, g.projectId())).isEqualTo("IN_PROGRESS");
        assertThat(
            jdbc.queryForObject("select count(*) from cf_project where id=? and deleted_at is null", Integer.class, g.projectId())
        ).isEqualTo(1);
    }

    @Test
    void headKeepsOwnSessionAndNotificationControls() throws Exception {
        Graph g = graph();
        // own profile and notifications are personal, not department data: the write block does not swallow them
        assertThat(status(post("/api/notifications/999999/read").contentType(MediaType.APPLICATION_JSON).content("{}"), g.head()))
            .isNotEqualTo(403)
            .isNotEqualTo(401);
        assertThat(status(post("/api/auth/logout"), g.head())).isBetween(200, 204);
    }

    @Test
    void administratorAssignsHeadRoleToUsersAndInvitations() throws Exception {
        Graph g = graph();
        String email = "head-created-" + UUID.randomUUID() + "@campusflow.local";
        var created = mvc
            .perform(
                post("/api/admin/users")
                    .header("Authorization", g.admin().bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "firstName",
                                "Head",
                                "lastName",
                                "Created",
                                "email",
                                email,
                                "password",
                                PASSWORD,
                                "role",
                                "HEAD",
                                "preferredLocale",
                                "kk"
                            )
                        )
                    )
            )
            .andReturn()
            .getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        JsonNode user = json.readTree(created.getContentAsString());
        assertThat(user.path("role").asString()).isEqualTo("HEAD");
        assertThat(
            jdbc.queryForObject("select authority_name from jhi_user_authority where user_id=?", String.class, user.path("id").asLong())
        ).isEqualTo("ROLE_HEAD");

        // the new head signs in and reads analytics, a head is neither a student nor a mentor
        User created2 = login(email);
        assertThat(status(get("/api/admin/analytics/mentors"), created2)).isEqualTo(200);
        assertThat(
            jdbc.queryForObject(
                "select cf_is_student(?) or cf_is_mentor(?)",
                Boolean.class,
                user.path("id").asLong(),
                user.path("id").asLong()
            )
        ).isFalse();

        // and the role can be filtered and changed back by the administrator
        var filtered = mvc
            .perform(get("/api/admin/users").param("role", "HEAD").header("Authorization", g.admin().bearer()))
            .andReturn()
            .getResponse();
        assertThat(filtered.getStatus()).isEqualTo(200);
        assertThat(filtered.getContentAsString()).contains(email);

        var invitation = mvc
            .perform(
                post("/api/admin/invitations")
                    .header("Authorization", g.admin().bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json.writeValueAsString(
                            Map.of(
                                "email",
                                "head-invite-" + UUID.randomUUID() + "@campusflow.local",
                                "role",
                                "HEAD",
                                "preferredLocale",
                                "ru"
                            )
                        )
                    )
            )
            .andReturn()
            .getResponse();
        assertThat(invitation.getStatus()).isEqualTo(201);
        assertThat(json.readTree(invitation.getContentAsString()).path("invitation").path("role").asString()).isEqualTo("HEAD");
    }

    private User session(String authority) throws Exception {
        String email = "head-role-" + UUID.randomUUID() + "@campusflow.local";
        long id = tx.execute(s -> {
            long created = jdbc.queryForObject(
                "insert into jhi_user(id, login, password_hash, first_name, last_name, email, activated, lang_key, created_by) " +
                    "values (nextval('sequence_generator'), ?, ?, 'Head', 'Role', ?, true, 'en', 'system') returning id",
                Long.class,
                "hr-" + UUID.randomUUID(),
                passwords.encode(PASSWORD),
                email
            );
            jdbc.update("insert into jhi_user_authority(user_id, authority_name) values (?, ?)", created, authority);
            return created;
        });
        User user = login(email);
        return new User(id, user.token());
    }

    private User login(String email) throws Exception {
        var res = mvc
            .perform(
                post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))
            )
            .andReturn()
            .getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        JsonNode body = json.readTree(res.getContentAsString());
        return new User(0, body.path("token").asString());
    }

    private record User(long id, String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
