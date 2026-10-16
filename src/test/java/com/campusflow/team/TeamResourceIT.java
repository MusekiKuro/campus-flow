package com.campusflow.team;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.time.Instant;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@Import(TeamResourceIT.ClosedTeamResponseFixture.class)
class TeamResourceIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;

    @Test
    void teamRoutesHonorCanonicalShapeAndCurrentMembership() throws Exception {
        Session leader = session("Route", "Leader");
        Session outsider = session("Route", "Outsider");
        String name = "Route Team " + UUID.randomUUID();
        var created = mvc.perform(post("/api/teams").header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("name", name, "description", "About"))))
            .andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        var body = json.readTree(created.getContentAsString());
        long id = body.path("id").asLong();
        long version = body.path("version").asLong();
        assertThat(body.path("leaderId").asLong()).isEqualTo(leader.id());
        assertThat(body.path("memberCount").asInt()).isEqualTo(1);
        CanonicalTeamResponseSchema.validate(body, "TeamDTO");
        assertThat(body.has("closedAt")).isFalse();
        assertThat(body.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()))
            .isEqualTo(Set.of("id", "name", "description", "leaderId", "memberCount", "version", "createdAt"));
        assertThat(mvc.perform(get("/api/teams/{id}", id).header("Authorization", bearer(outsider))).andReturn().getResponse().getStatus())
            .isEqualTo(404);
        assertThat(mvc.perform(get("/api/teams/{id}/members", id).header("Authorization", bearer(outsider))).andReturn().getResponse().getStatus())
            .isEqualTo(404);
        var member = json.readTree(mvc.perform(get("/api/teams/{id}/members", id).header("Authorization", bearer(leader)))
            .andReturn().getResponse().getContentAsString()).get(0);
        assertThat(member.properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()))
            .isEqualTo(Set.of("id", "teamId", "user", "role", "joinedAt", "version"));
        assertThat(member.path("user").properties().stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()))
            .isEqualTo(Set.of("id", "firstName", "lastName"));
        var update = mvc.perform(put("/api/teams/{id}", id).header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "name", name + " Updated", "description", "New text", "expectedVersion", version)))).andReturn().getResponse();
        assertThat(update.getStatus()).isEqualTo(200);
        assertThat(json.readTree(update.getContentAsString()).path("version").asLong()).isEqualTo(version+1);
        CanonicalTeamResponseSchema.validate(json.readTree(update.getContentAsString()), "TeamDTO");
        assertThat(mvc.perform(put("/api/teams/{id}", id).header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "name", name + " Stale", "description", "New text", "expectedVersion", version))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        var catalog = json.readTree(mvc.perform(get("/api/team-catalog").header("Authorization", bearer(outsider))
            .param("search", name + " Updated")).andReturn().getResponse().getContentAsString());
        assertThat(catalog.path("content").size()).isEqualTo(1);
        assertThat(catalog.path("content").get(0).path("teamId").asLong()).isEqualTo(id);
    }

    @Test
    void joinAndInvitationRoutesRequireCorrectDecider() throws Exception {
        Session leader = session("Route", "InviteLeader");
        Session student = session("Route", "InviteStudent");
        var team = json.readTree(mvc.perform(post("/api/teams").header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "name", "Request Route " + UUID.randomUUID(), "description", "About"))))
            .andReturn().getResponse().getContentAsString());
        long teamId = team.path("id").asLong();
        var joinResponse = mvc.perform(post("/api/teams/{id}/join-requests", teamId)
            .header("Authorization", bearer(student))).andReturn().getResponse();
        assertThat(joinResponse.getStatus()).isEqualTo(201);
        var join = json.readTree(joinResponse.getContentAsString());
        CanonicalTeamResponseSchema.validate(join, "MembershipRequestDTO");
        assertThat(join.has("decidedAt")).isFalse();
        long requestId = join.path("id").asLong();
        long version = join.path("version").asLong();
        byte[] decision = json.writeValueAsBytes(Map.of("decision", "ACCEPT", "expectedVersion", version));
        assertThat(mvc.perform(post("/api/membership-requests/{id}/decision", requestId)
            .header("Authorization", bearer(student)).contentType(MediaType.APPLICATION_JSON).content(decision))
            .andReturn().getResponse().getStatus()).isEqualTo(403);
        var accepted = mvc.perform(post("/api/membership-requests/{id}/decision", requestId)
            .header("Authorization", bearer(leader)).contentType(MediaType.APPLICATION_JSON).content(decision))
            .andReturn().getResponse();
        assertThat(accepted.getStatus()).isEqualTo(200);
        assertThat(json.readTree(accepted.getContentAsString()).path("status").asText()).isEqualTo("ACCEPTED");
        var acceptedBody = json.readTree(accepted.getContentAsString());
        CanonicalTeamResponseSchema.validate(acceptedBody, "MembershipRequestDTO");
        assertThat(acceptedBody.has("decidedAt")).isTrue();
        assertThat(OffsetDateTime.parse(acceptedBody.path("decidedAt").asText()).getOffset()).isEqualTo(java.time.ZoneOffset.UTC);
        assertThat(mvc.perform(get("/api/teams/{id}", teamId).header("Authorization", bearer(student)))
            .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(post("/api/teams/{id}/invitations", teamId)
            .header("Authorization", bearer(leader)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("userId", student.id())))).andReturn().getResponse().getStatus())
            .isEqualTo(409);
    }

    @Test
    void requestMutationsHideUnknownAndInvisibleIdsButRejectVisibleWrongActions() throws Exception {
        Session leader = session("Scope", "Leader");
        Session student = session("Scope", "Student");
        Session invited = session("Scope", "Invited");
        Session outsider = session("Scope", "Outsider");
        Session admin = session("Scope", "Admin", "ROLE_ADMIN");
        long teamId = createTeam(leader, "Scope");
        var join = json.readTree(mvc.perform(post("/api/teams/{id}/join-requests", teamId)
            .header("Authorization", bearer(student))).andReturn().getResponse().getContentAsString());
        long joinId = join.path("id").asLong();
        long joinVersion = join.path("version").asLong();
        var invitation = json.readTree(mvc.perform(post("/api/teams/{id}/invitations", teamId)
            .header("Authorization", bearer(leader)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("userId", invited.id())))).andReturn().getResponse().getContentAsString());
        CanonicalTeamResponseSchema.validate(invitation, "MembershipRequestDTO");
        assertThat(invitation.has("decidedAt")).isFalse();
        long inviteId = invitation.path("id").asLong();
        long inviteVersion = invitation.path("version").asLong();

        for (Session hidden : new Session[] {outsider, admin}) {
            assertThat(decideStatus(hidden, joinId, joinVersion)).isEqualTo(404);
            assertThat(cancelStatus(hidden, joinId, joinVersion)).isEqualTo(404);
            assertThat(decideStatus(hidden, inviteId, inviteVersion)).isEqualTo(404);
            assertThat(cancelStatus(hidden, inviteId, inviteVersion)).isEqualTo(404);
        }
        assertThat(decideStatus(admin, joinId, joinVersion + 1)).isEqualTo(404);
        assertThat(cancelStatus(outsider, inviteId, inviteVersion + 1)).isEqualTo(404);
        assertThat(decideStatus(student, joinId, joinVersion)).isEqualTo(403);
        assertThat(cancelStatus(leader, joinId, joinVersion)).isEqualTo(403);
        assertThat(decideStatus(leader, inviteId, inviteVersion)).isEqualTo(403);
        assertThat(cancelStatus(invited, inviteId, inviteVersion)).isEqualTo(403);
        for (Session visible : new Session[] {leader, student, invited}) {
            assertThat(decideStatus(visible, Long.MAX_VALUE, 0)).isEqualTo(404);
            assertThat(cancelStatus(visible, Long.MAX_VALUE, 0)).isEqualTo(404);
        }
        assertThat(jdbc.queryForObject("select count(*) from cf_team_member where team_id=?", Integer.class, teamId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_team_membership_request where team_id=? and status='PENDING'", Integer.class, teamId)).isEqualTo(2);
    }

    @Test
    void currentNonStudentGetsForbiddenWithoutLosingSessionOrLeavingPartialWrites() throws Exception {
        Session leader = session("Role", "Leader");
        Session mentor = session("Role", "Mentor", "ROLE_MENTOR");
        Session admin = session("Role", "Admin", "ROLE_ADMIN");
        long teamId = createTeam(leader, "Role");
        long beforeTeams = jdbc.queryForObject("select count(*) from cf_team", Long.class);
        long beforeRequests = jdbc.queryForObject("select count(*) from cf_team_membership_request", Long.class);
        for (Session actor : new Session[] {mentor, admin}) {
            var create = mvc.perform(post("/api/teams").header("Authorization", bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                    "name", "Forbidden " + UUID.randomUUID(), "description", "Description")))).andReturn().getResponse();
            assertThat(create.getStatus()).isEqualTo(403);
            assertThat(json.readTree(create.getContentAsString()).path("code").asText()).isEqualTo("action.forbidden");
            var join = mvc.perform(post("/api/teams/{id}/join-requests", teamId)
                .header("Authorization", bearer(actor))).andReturn().getResponse();
            assertThat(join.getStatus()).isEqualTo(403);
            assertThat(json.readTree(join.getContentAsString()).path("code").asText()).isEqualTo("action.forbidden");
            assertThat(mvc.perform(get("/api/account").header("Authorization", bearer(actor))).andReturn().getResponse().getStatus())
                .isEqualTo(200);
        }
        assertThat(jdbc.queryForObject("select count(*) from cf_team", Long.class)).isEqualTo(beforeTeams);
        assertThat(jdbc.queryForObject("select count(*) from cf_team_membership_request", Long.class)).isEqualTo(beforeRequests);
    }

    @Test
    void populatedClosedAtSerializesAsCanonicalUtcDateTimeThroughHttp() throws Exception {
        Session reader = session("Closed", "Reader");
        var response = mvc.perform(get("/api/test/cf04/closed-team-response")
            .header("Authorization", bearer(reader))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        var body = json.readTree(response.getContentAsString());
        CanonicalTeamResponseSchema.validate(body, "TeamDTO");
        assertThat(body.has("closedAt")).isTrue();
        assertThat(OffsetDateTime.parse(body.path("closedAt").asText()).getOffset()).isEqualTo(java.time.ZoneOffset.UTC);
        assertThat(Instant.parse(body.path("closedAt").asText())).isEqualTo(Instant.parse("2026-10-11T13:45:00Z"));
    }

    @RestController
    static class ClosedTeamResponseFixture {
        @GetMapping("/api/test/cf04/closed-team-response")
        TeamDTO closedTeam() {
            return new TeamDTO(1L, "Archived", "Description", 1L, 0, 1L,
                Instant.parse("2026-10-10T12:00:00Z"), Instant.parse("2026-10-11T13:45:00Z"));
        }
    }

    private long createTeam(Session leader, String namePrefix) throws Exception {
        var created = mvc.perform(post("/api/teams").header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "name", namePrefix + " " + UUID.randomUUID(), "description", "Description")))).andReturn().getResponse();
        assertThat(created.getStatus()).isEqualTo(201);
        return json.readTree(created.getContentAsString()).path("id").asLong();
    }

    private int decideStatus(Session actor, long id, long version) throws Exception {
        return mvc.perform(post("/api/membership-requests/{id}/decision", id)
            .header("Authorization", bearer(actor)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("decision", "ACCEPT", "expectedVersion", version))))
            .andReturn().getResponse().getStatus();
    }

    private int cancelStatus(Session actor, long id, long version) throws Exception {
        return mvc.perform(post("/api/membership-requests/{id}/cancel", id)
            .header("Authorization", bearer(actor)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", version))))
            .andReturn().getResponse().getStatus();
    }

    private Session session(String first, String last) throws Exception {
        return session(first, last, "ROLE_USER");
    }

    private Session session(String first, String last, String authority) throws Exception {
        String email = "cf04-route-" + UUID.randomUUID() + "@example.test";
        long id = tx.execute(s -> {
            long created = jdbc.queryForObject(
                "insert into jhi_user(id,login,password_hash,first_name,last_name,email,activated,lang_key,created_by,created_date) " +
                    "values (nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id",
                Long.class, "cf-" + UUID.randomUUID(), passwords.encode("cf04-route-password"), first, last, email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", created, authority);
            return created;
        });
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", email, "password", "cf04-route-password"))))
            .andReturn().getResponse();
        assertThat(login.getStatus()).isEqualTo(200);
        return new Session(id, json.readTree(login.getContentAsString()).path("token").asText());
    }

    private String bearer(Session session) { return "Bearer " + session.token(); }
    private record Session(long id, String token) {}
}
