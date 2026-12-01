package com.campusflow.showcase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import com.campusflow.shared.DeadlinePolicy;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class ShowcaseIT {

    private static final String PASSWORD = "cf-showcase-password";
    private static final Set<String> PUBLIC_FIELDS = Set.of(
        "projectId",
        "title",
        "publicSummary",
        "category",
        "teamName",
        "members",
        "mentorName",
        "completedOn",
        "externalDemoUrl"
    );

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

    @Test
    void fullWorkflowEnforcesRolesDoubleConfirmationAndPublicPrivacyBoundary() throws Exception {
        User admin = user("ROLE_ADMIN", "Admin", "Root");
        User mentor = user("ROLE_MENTOR", "Mira", "Mentor");
        User otherMentor = user("ROLE_MENTOR", "Other", "Mentor");
        User leader = user("ROLE_USER", "Lena", "Leader");
        User member = user("ROLE_USER", "Mark", "Member");
        User removed = user("ROLE_USER", "Rita", "Removed");
        User outsider = user("ROLE_USER", "Olga", "Outsider");
        long categoryId = category();
        long teamId = team(leader.id(), member.id());
        long projectId = project(teamId, categoryId, mentor.id(), "REVIEW", "Showcase Alpha " + UUID.randomUUID());
        snapshot(projectId, leader.id(), "LEADER");
        snapshot(projectId, member.id(), "PROJECT_MEMBER");
        snapshot(projectId, removed.id(), "PROJECT_MEMBER");
        String secretTask = "SECRET-TASK-" + UUID.randomUUID();
        tx.executeWithoutResult(s -> {
            jdbc.update(
                "insert into cf_task(project_id, title, description, assignee_id, status, priority, deadline, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, 'private', ?, 'DONE', 'MEDIUM', ?, ?, ?)",
                projectId,
                secretTask,
                leader.id(),
                LocalDate.now(DeadlinePolicy.ALMATY),
                leader.id(),
                leader.id()
            );
        });

        // Not COMPLETED: cannot be recommended, and anonymous never sees it.
        assertThat(
            status(
                post("/api/projects/" + projectId + "/showcase/recommend").header("Authorization", mentor.bearer()),
                recommend(null, "Summary", null)
            )
        ).isEqualTo(409);
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status = 'COMPLETED' where id = ?", projectId));
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_project_history(project_id, event_type, actor_id, previous_status, new_status, occurred_at, created_by_user_id, updated_by_user_id) " +
                    "values (?, 'COMPLETED', ?, 'REVIEW', 'COMPLETED', now(), ?, ?)",
                projectId,
                mentor.id(),
                mentor.id(),
                mentor.id()
            )
        );

        // Visibility of the management view: only leader, assigned mentor, admin.
        assertThat(status(get("/api/projects/" + projectId + "/showcase").header("Authorization", member.bearer()))).isEqualTo(404);
        assertThat(status(get("/api/projects/" + projectId + "/showcase").header("Authorization", outsider.bearer()))).isEqualTo(404);
        assertThat(status(get("/api/projects/" + projectId + "/showcase").header("Authorization", otherMentor.bearer()))).isEqualTo(404);
        assertThat(status(get("/api/projects/" + projectId + "/showcase"))).isEqualTo(401);
        JsonNode initial = body(get("/api/projects/" + projectId + "/showcase").header("Authorization", mentor.bearer()));
        assertThat(initial.path("canRecommend").asBoolean()).isTrue();
        assertThat(initial.path("state").isMissingNode()).isTrue();

        // Recommend: leader, member, other mentor cannot; bad urls rejected.
        String recommendUrl = "/api/projects/" + projectId + "/showcase/recommend";
        assertThat(status(post(recommendUrl).header("Authorization", leader.bearer()), recommend(null, "Summary", null))).isEqualTo(403);
        assertThat(status(post(recommendUrl).header("Authorization", member.bearer()), recommend(null, "Summary", null))).isEqualTo(404);
        assertThat(status(post(recommendUrl).header("Authorization", otherMentor.bearer()), recommend(null, "Summary", null))).isEqualTo(
            404
        );
        assertThat(status(post(recommendUrl), recommend(null, "Summary", null))).isEqualTo(401);
        assertThat(
            status(post(recommendUrl).header("Authorization", mentor.bearer()), recommend(null, "Summary", "javascript:alert(1)"))
        ).isEqualTo(400);
        assertThat(
            status(post(recommendUrl).header("Authorization", mentor.bearer()), recommend(null, "Summary", "http://insecure.example"))
        ).isEqualTo(400);
        assertThat(status(post(recommendUrl).header("Authorization", mentor.bearer()), recommend(null, "   ", null))).isEqualTo(400);
        JsonNode recommended = body(post(recommendUrl).header("Authorization", mentor.bearer()), recommend(null, "Draft summary", null));
        assertThat(recommended.path("state").asString()).isEqualTo("RECOMMENDED");
        assertThat(recommended.path("canConsent").asBoolean()).isFalse();
        long version = recommended.path("version").asLong();

        // Anonymous sees nothing yet (RECOMMENDED is not public).
        assertThat(status(get("/api/public/showcase/" + projectId))).isEqualTo(404);
        assertThat(body(get("/api/public/showcase")).path("content").toString()).doesNotContain("Showcase Alpha");

        // Publish needs leader consent first; mentor never publishes.
        String publishUrl = "/api/projects/" + projectId + "/showcase/publish";
        assertThat(status(post(publishUrl).header("Authorization", admin.bearer()), versionBody(version))).isEqualTo(409);
        assertThat(status(post(publishUrl).header("Authorization", mentor.bearer()), versionBody(version))).isEqualTo(403);

        // Consent: only the leader; plain member and mentor cannot; summary can be edited; stale version conflicts.
        String consentUrl = "/api/projects/" + projectId + "/showcase/consent";
        assertThat(status(post(consentUrl).header("Authorization", member.bearer()), consentBody(version, "x", null))).isEqualTo(404);
        assertThat(status(post(consentUrl).header("Authorization", mentor.bearer()), consentBody(version, "x", null))).isEqualTo(403);
        assertThat(status(post(consentUrl).header("Authorization", admin.bearer()), consentBody(version, "x", null))).isEqualTo(403);
        assertThat(status(post(consentUrl).header("Authorization", leader.bearer()), consentBody(version + 5, "x", null))).isEqualTo(409);
        assertThat(
            status(post(consentUrl).header("Authorization", leader.bearer()), consentBody(version, "x", "data:text/html;base64,AAAA"))
        ).isEqualTo(400);
        JsonNode consented = body(
            post(consentUrl).header("Authorization", leader.bearer()),
            consentBody(version, "Final public summary", "https://demo.example.kz/app")
        );
        assertThat(consented.path("leaderConsentedAt").asString()).isNotBlank();
        assertThat(consented.path("publicSummary").asString()).isEqualTo("Final public summary");
        assertThat(consented.path("canPublish").asBoolean()).isFalse(); // leader view: admin only
        long consentedVersion = consented.path("version").asLong();

        // Stale publish conflicts, admin publishes.
        assertThat(status(post(publishUrl).header("Authorization", admin.bearer()), versionBody(version))).isEqualTo(409);
        JsonNode published = body(post(publishUrl).header("Authorization", admin.bearer()), versionBody(consentedVersion));
        assertThat(published.path("state").asString()).isEqualTo("PUBLISHED");
        assertThat(published.path("canHide").asBoolean()).isTrue();

        // Public detail: anonymous, exact whitelist, snapshot members only, no private markers.
        MockHttpServletResponse detail = mvc
            .perform(get("/api/public/showcase/" + projectId))
            .andReturn()
            .getResponse();
        assertThat(detail.getStatus()).isEqualTo(200);
        String raw = detail.getContentAsString();
        JsonNode item = json.readTree(raw);
        Set<String> names = new HashSet<>();
        item.propertyNames().forEach(names::add);
        assertThat(PUBLIC_FIELDS).containsAll(names);
        assertThat(item.path("publicSummary").asString()).isEqualTo("Final public summary");
        assertThat(item.path("externalDemoUrl").asString()).isEqualTo("https://demo.example.kz/app");
        assertThat(item.path("mentorName").asString()).isEqualTo("Mira Mentor");
        Set<String> members = new HashSet<>();
        item.path("members").forEach(n -> members.add(n.asString()));
        assertThat(members).containsExactlyInAnyOrder("Lena Leader", "Mark Member", "Rita Removed");
        assertThat(raw)
            .doesNotContain(secretTask)
            .doesNotContain("@campusflow.local")
            .doesNotContain("score")
            .doesNotContain("Score")
            .doesNotContain("feedback")
            .doesNotContain("description")
            .doesNotContain("Outsider");

        // List: anonymous, pagination limits, search, category filter.
        JsonNode list = body(get("/api/public/showcase").param("size", "24").param("categoryId", Long.toString(categoryId)));
        assertThat(list.path("size").asInt()).isEqualTo(24);
        assertThat(list.path("totalElements").asLong()).isEqualTo(1);
        assertThat(list.path("content").get(0).path("projectId").asLong()).isEqualTo(projectId);
        assertThat(body(get("/api/public/showcase").param("q", "showcase alpha")).path("totalElements").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(body(get("/api/public/showcase").param("q", "%")).path("totalElements").asLong()).isZero();
        assertThat(body(get("/api/public/showcase").param("categoryId", "999999999")).path("totalElements").asLong()).isZero();
        assertThat(status(get("/api/public/showcase").param("size", "25"))).isEqualTo(400);
        assertThat(status(get("/api/public/showcase").param("size", "0"))).isEqualTo(400);
        assertThat(status(get("/api/public/showcase").param("page", "-1"))).isEqualTo(400);
        assertThat(body(get("/api/public/showcase/categories")).toString()).contains("nameEn");
        // Non-GET on the public prefix stays closed.
        assertThat(status(post("/api/public/showcase"), "{}")).isEqualTo(401);

        // Hide: mentor/leader forbidden, admin hides, public disappears; stale version conflicts.
        String hideUrl = "/api/projects/" + projectId + "/showcase/hide";
        long publishedVersion = published.path("version").asLong();
        assertThat(status(post(hideUrl).header("Authorization", leader.bearer()), versionBody(publishedVersion))).isEqualTo(403);
        assertThat(status(post(hideUrl).header("Authorization", mentor.bearer()), versionBody(publishedVersion))).isEqualTo(403);
        assertThat(status(post(hideUrl).header("Authorization", admin.bearer()), versionBody(publishedVersion - 1))).isEqualTo(409);
        JsonNode hidden = body(post(hideUrl).header("Authorization", admin.bearer()), versionBody(publishedVersion));
        assertThat(hidden.path("state").asString()).isEqualTo("HIDDEN");
        assertThat(status(get("/api/public/showcase/" + projectId))).isEqualTo(404);
        assertThat(
            body(get("/api/public/showcase").param("categoryId", Long.toString(categoryId)))
                .path("totalElements")
                .asLong()
        ).isZero();

        // Re-recommendation after hiding resets consent.
        JsonNode again = body(
            post(recommendUrl).header("Authorization", admin.bearer()),
            recommend(hidden.path("version").asLong(), "Second round", null)
        );
        assertThat(again.path("state").asString()).isEqualTo("RECOMMENDED");
        assertThat(again.path("leaderConsentedAt").isMissingNode()).isTrue();
    }

    @Test
    void publishedRowOfNonCompletedOrDeletedProjectIsNeverPublic() throws Exception {
        User mentor = user("ROLE_MENTOR", "Mia", "Mentor");
        User leader = user("ROLE_USER", "Leo", "Leader");
        long categoryId = category();
        long teamId = team(leader.id());
        long completedId = project(teamId, categoryId, mentor.id(), "COMPLETED", "Sneaky " + UUID.randomUUID());
        long reviewId = project(teamId, categoryId, mentor.id(), "REVIEW", "Sneaky review " + UUID.randomUUID());
        long deletedId = project(teamId, categoryId, mentor.id(), "REVIEW", "Sneaky deleted " + UUID.randomUUID());
        for (long id : new long[] { completedId, reviewId, deletedId }) {
            snapshot(id, leader.id(), "LEADER");
            publishedRow(id, mentor.id(), leader.id());
        }
        // A completed project is read-only (DB trigger), so the non-public cases use projects that were never completed.
        assertThat(status(get("/api/public/showcase/" + completedId))).isEqualTo(200);
        assertThat(status(get("/api/public/showcase/" + reviewId))).isEqualTo(404);
        tx.executeWithoutResult(s ->
            jdbc.update("update cf_project set deleted_at = now(), deleted_by_user_id = ? where id = ?", leader.id(), deletedId)
        );
        assertThat(status(get("/api/public/showcase/" + deletedId))).isEqualTo(404);
    }

    private void publishedRow(long projectId, long mentorId, long leaderId) {
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_project_showcase(project_id, state, public_summary, recommended_by_user_id, recommended_at, leader_consented_by_user_id, " +
                    "leader_consented_at, published_by_user_id, published_at) values (?, 'PUBLISHED', 'Summary', ?, now(), ?, now(), ?, now())",
                projectId,
                mentorId,
                leaderId,
                mentorId
            )
        );
    }

    @Test
    void databaseRejectsUnsafeDemoUrlsAndPublishedWithoutConsent() throws Exception {
        User mentor = user("ROLE_MENTOR", "Dan", "Mentor");
        User leader = user("ROLE_USER", "Dina", "Leader");
        long projectId = project(team(leader.id()), category(), mentor.id(), "COMPLETED", "Constraint " + UUID.randomUUID());
        for (String url : new String[] { "javascript:alert(1)", "http://insecure.example", "https://a b", "https://x\\y" }) {
            assertThatThrownBy(() ->
                jdbc.update(
                    "insert into cf_project_showcase(project_id, state, public_summary, external_demo_url, recommended_by_user_id, recommended_at) " +
                        "values (?, 'RECOMMENDED', 's', ?, ?, now())",
                    projectId,
                    url,
                    mentor.id()
                )
            ).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        assertThatThrownBy(() ->
            jdbc.update(
                "insert into cf_project_showcase(project_id, state, public_summary, recommended_by_user_id, recommended_at, published_by_user_id, published_at) " +
                    "values (?, 'PUBLISHED', 's', ?, now(), ?, now())",
                projectId,
                mentor.id(),
                mentor.id()
            )
        ).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    // --- helpers -----------------------------------------------------------------------------------

    private int status(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder) throws Exception {
        var r = mvc.perform(builder).andReturn();
        if (r.getResponse().getStatus() >= 500) System.out.println(
            "DIAG-SC " + r.getResponse().getContentAsString() + " ex=" + r.getResolvedException()
        );
        return r.getResponse().getStatus();
    }

    private int status(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder, String content)
        throws Exception {
        var r = mvc.perform(builder.contentType(MediaType.APPLICATION_JSON).content(content)).andReturn();
        if (r.getResponse().getStatus() >= 500) System.out.println(
            "DIAG-SC " + r.getResponse().getContentAsString() + " ex=" + r.getResolvedException()
        );
        return r.getResponse().getStatus();
    }

    private JsonNode body(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder) throws Exception {
        var response = mvc.perform(builder).andReturn().getResponse();
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return json.readTree(response.getContentAsString());
    }

    private JsonNode body(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder, String content)
        throws Exception {
        return body(builder.contentType(MediaType.APPLICATION_JSON).content(content));
    }

    private String recommend(Long expectedVersion, String summary, String url) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        if (expectedVersion != null) map.put("expectedVersion", expectedVersion);
        map.put("publicSummary", summary);
        if (url != null) map.put("externalDemoUrl", url);
        return json.writeValueAsString(map);
    }

    private String consentBody(long version, String summary, String url) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("expectedVersion", version);
        map.put("publicSummary", summary);
        if (url != null) map.put("externalDemoUrl", url);
        return json.writeValueAsString(map);
    }

    private String versionBody(long version) {
        return json.writeValueAsString(Map.of("expectedVersion", version));
    }

    private User user(String authority, String firstName, String lastName) throws Exception {
        String email = "showcase-" + UUID.randomUUID() + "@campusflow.local";
        long createdUserId = tx.execute(s -> {
            long id = jdbc.queryForObject(
                "insert into jhi_user(id, login, password_hash, first_name, last_name, email, activated, lang_key, created_by) " +
                    "values (nextval('sequence_generator'), ?, ?, ?, ?, ?, true, 'en', 'system') returning id",
                Long.class,
                "sc-" + UUID.randomUUID(),
                passwords.encode(PASSWORD),
                firstName,
                lastName,
                email
            );
            jdbc.update("insert into jhi_user_authority(user_id, authority_name) values (?, ?)", id, authority);
            return id;
        });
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
        return new User(createdUserId, body.path("token").asString());
    }

    private long category() {
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_category(name_kk, name_ru, name_en, active) values (?, ?, ?, true) returning id",
                Long.class,
                "kk-" + UUID.randomUUID(),
                "ru-" + UUID.randomUUID(),
                "en-" + UUID.randomUUID()
            )
        );
    }

    private long team(long leaderId, long... memberIds) {
        return tx.execute(s -> {
            long teamId = jdbc.queryForObject(
                "insert into cf_team(name, description, created_by_user_id, updated_by_user_id) values (?, 'Team', ?, ?) returning id",
                Long.class,
                "Team " + UUID.randomUUID(),
                leaderId,
                leaderId
            );
            jdbc.update("insert into cf_team_member(team_id, user_id, role, joined_at) values (?, ?, 'LEADER', now())", teamId, leaderId);
            for (long memberId : memberIds) {
                jdbc.update(
                    "insert into cf_team_member(team_id, user_id, role, joined_at) values (?, ?, 'MEMBER', now())",
                    teamId,
                    memberId
                );
            }
            return teamId;
        });
    }

    private long project(long teamId, long categoryId, long mentorId, String status, String title) {
        LocalDate today = LocalDate.now(DeadlinePolicy.ALMATY);
        return tx.execute(s ->
            jdbc.queryForObject(
                "insert into cf_project(team_id, category_id, mentor_id, title, description, status, start_date, deadline, " +
                    "submission_number, problem_flag, created_by_user_id, updated_by_user_id) " +
                    "values (?, ?, ?, ?, 'Private project description', ?, ?, ?, 1, false, ?, ?) returning id",
                Long.class,
                teamId,
                categoryId,
                mentorId,
                title,
                status,
                today.minusDays(5),
                today.plusDays(10),
                mentorId,
                mentorId
            )
        );
    }

    private void snapshot(long projectId, long userId, String source) {
        tx.executeWithoutResult(s ->
            jdbc.update(
                "insert into cf_submission_member_snapshot(project_id, submission_number, user_id, source, captured_at) values (?, 1, ?, ?, now())",
                projectId,
                userId,
                source
            )
        );
    }

    private record User(long id, String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
