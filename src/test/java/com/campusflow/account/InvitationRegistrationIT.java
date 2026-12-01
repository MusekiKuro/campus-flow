package com.campusflow.account;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campusflow.IntegrationTest;
import com.campusflow.domain.User;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.AuthorityRepository;
import com.campusflow.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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

/** Invitation-only registration end to end (requires Docker/Testcontainers like the other *IT classes). */
@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@TestPropertySource(properties = "campusflow.registration.invite-required=true")
class InvitationRegistrationIT {

    private static final String PASSWORD = "Invite-Test-Passw0rd";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    UserRepository users;

    @Autowired
    AuthorityRepository authorities;

    @Autowired
    PasswordEncoder passwords;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate transactions;

    private final String tag = "inv-" + UUID.randomUUID().toString().substring(0, 8);
    private final List<Long> userIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        jdbc.update("delete from cf_invitation where email like ?", tag + "%");
        AccountTestSupport.disableUsers(jdbc, transactions, userIds);
    }

    private String adminToken() throws Exception {
        User admin = AccountTestSupport.createUser(users, authorities, passwords, tag + "-admin@example.org", GlobalRole.ADMIN, true);
        userIds.add(admin.getId());
        return AccountTestSupport.login(mvc, json, admin.getEmail(), AccountTestSupport.ADMIN_PASSWORD);
    }

    private String email(String name) {
        return tag + "-" + name + "@example.org";
    }

    private JsonNode invite(String adminToken, String email, GlobalRole role) throws Exception {
        MvcResult result = mvc
            .perform(
                post("/api/admin/invitations")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(Map.of("email", email, "role", role.name(), "preferredLocale", "kk")))
            )
            .andExpect(status().isCreated())
            .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private static String tokenOf(JsonNode issued) {
        String url = issued.path("inviteUrl").asText();
        return url.substring(url.indexOf("invite=") + "invite=".length());
    }

    private byte[] registration(String token, String email) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>(
            Map.of("firstName", "Invited", "lastName", "User", "email", email, "password", PASSWORD, "preferredLocale", "en")
        );
        if (token != null) body.put("inviteToken", token);
        return json.writeValueAsBytes(body);
    }

    @Test
    void registrationWithoutOrWithBogusTokenIsForbidden() throws Exception {
        mvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registration(null, email("open")))
        )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("registration.inviteRequired"));
        mvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registration(InvitationTokens.generate(), email("bogus")))
        )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("registration.inviteRequired"));
        mvc.perform(get("/api/auth/invitation").header("X-Invitation-Token", InvitationTokens.generate()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("invitation.invalid"));
        mvc.perform(get("/api/auth/invitation")).andExpect(status().isNotFound());
    }

    @Test
    void invitationRegistersOnceWithEmailAndRoleFromTheInvitation() throws Exception {
        String admin = adminToken();
        JsonNode issued = invite(admin, email("mentor").toUpperCase(java.util.Locale.ROOT), GlobalRole.MENTOR);
        String token = tokenOf(issued);
        assertEquals(email("mentor"), issued.path("invitation").path("email").asText());
        assertEquals("PENDING", issued.path("invitation").path("status").asText());
        assertEquals(0, jdbc.queryForObject("select count(*) from cf_invitation where token_hash=?", Integer.class, token));
        assertEquals(
            1,
            jdbc.queryForObject("select count(*) from cf_invitation where token_hash=?", Integer.class, InvitationTokens.hash(token))
        );

        mvc.perform(get("/api/auth/invitation").header("X-Invitation-Token", token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value(email("mentor")))
            .andExpect(jsonPath("$.role").value("MENTOR"))
            .andExpect(jsonPath("$.preferredLocale").value("kk"));

        MvcResult created = mvc
            .perform(
                post("/api/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(registration(token, email("attacker")))
            )
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("MENTOR"))
            .andExpect(jsonPath("$.email").value(email("mentor")))
            .andReturn();
        userIds.add(json.readTree(created.getResponse().getContentAsString()).path("id").asLong());
        AccountTestSupport.login(mvc, json, email("mentor"), PASSWORD);

        mvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registration(token, email("second")))
        )
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("registration.inviteRequired"));
        mvc.perform(get("/api/auth/invitation").header("X-Invitation-Token", token)).andExpect(status().isNotFound());
        assertEquals("ACCEPTED", jdbc.queryForObject("select status from cf_invitation where email=?", String.class, email("mentor")));
    }

    @Test
    void revokedAndExpiredInvitationsAreRejectedWithTheSameAnswer() throws Exception {
        String admin = adminToken();
        JsonNode first = invite(admin, email("revoked"), GlobalRole.STUDENT);
        mvc.perform(
            post("/api/admin/invitations/" + first.path("invitation").path("id").asLong() + "/revoke").header(
                "Authorization",
                "Bearer " + admin
            )
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REVOKED"));
        mvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registration(tokenOf(first), email("revoked")))
        ).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/invitation").header("X-Invitation-Token", tokenOf(first)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("invitation.invalid"));

        JsonNode second = invite(admin, email("expired"), GlobalRole.STUDENT);
        org.assertj.core.api.Assertions.assertThat(
            jdbc.update("update cf_invitation set expires_at=now() - interval '1 minute' where email=?", email("expired"))
        )
            .as("expired invitation rows")
            .isEqualTo(1);
        System.out.println(
            "DIAG-INV " +
                jdbc.queryForList(
                    "select now() as db_now, expires_at, status, email, current_setting('TimeZone') as tz from cf_invitation where email=?",
                    email("expired")
                ) +
                " jvm=" +
                java.time.Instant.now() +
                " tz=" +
                java.util.TimeZone.getDefault().getID() +
                " cmp=" +
                jdbc.queryForList(
                    "select id, expires_at > ? as later from cf_invitation where email=?",
                    java.sql.Timestamp.from(java.time.Instant.now()),
                    email("expired")
                )
        );
        mvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registration(tokenOf(second), email("expired")))
        ).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/invitation").header("X-Invitation-Token", tokenOf(second)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("invitation.invalid"));
        mvc.perform(get("/api/admin/invitations?status=EXPIRED").header("Authorization", "Bearer " + admin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[?(@.email=='" + email("expired") + "')].status").value("EXPIRED"));
    }

    @Test
    void resendIssuesANewTokenAndInvalidatesTheOldOne() throws Exception {
        String admin = adminToken();
        JsonNode issued = invite(admin, email("resend"), GlobalRole.STUDENT);
        String oldToken = tokenOf(issued);
        MvcResult resent = mvc
            .perform(
                post("/api/admin/invitations/" + issued.path("invitation").path("id").asLong() + "/resend").header(
                    "Authorization",
                    "Bearer " + admin
                )
            )
            .andExpect(status().isOk())
            .andReturn();
        String newToken = tokenOf(json.readTree(resent.getResponse().getContentAsString()));
        assertNotEquals(oldToken, newToken);
        mvc.perform(get("/api/auth/invitation").header("X-Invitation-Token", oldToken)).andExpect(status().isNotFound());
        mvc.perform(get("/api/auth/invitation").header("X-Invitation-Token", newToken)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/invitations").header("Authorization", "Bearer " + admin))
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(newToken))))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("inviteUrl"))));
    }

    @Test
    void batchRejectsDuplicatesInvalidAndAlreadyRegisteredRowsIndividually() throws Exception {
        String admin = adminToken();
        mvc.perform(
            post("/api/admin/invitations/batch")
                .header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsBytes(
                        Map.of(
                            "emails",
                            List.of(email("a"), email("b"), email("A"), "not-an-email", tag + "-admin@example.org"),
                            "role",
                            "STUDENT",
                            "preferredLocale",
                            "ru"
                        )
                    )
                )
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.created").value(2))
            .andExpect(jsonPath("$.rejected").value(3))
            .andExpect(jsonPath("$.items[2].reason").value("invitation.duplicateInBatch"))
            .andExpect(jsonPath("$.items[3].reason").value("invitation.emailInvalid"))
            .andExpect(jsonPath("$.items[4].reason").value("invitation.alreadyRegistered"));
        mvc.perform(
            post("/api/admin/invitations")
                .header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("email", email("a"), "role", "STUDENT", "preferredLocale", "ru")))
        )
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("invitation.duplicate"));
        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i < 201; i++) tooMany.add(email("m" + i));
        mvc.perform(
            post("/api/admin/invitations/batch")
                .header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("emails", tooMany, "role", "STUDENT", "preferredLocale", "ru")))
        ).andExpect(status().isBadRequest());
    }

    @Test
    void onlyAdministratorsCanManageInvitations() throws Exception {
        User student = AccountTestSupport.createUser(users, authorities, passwords, tag + "-student@example.org", GlobalRole.STUDENT, true);
        userIds.add(student.getId());
        String token = AccountTestSupport.login(mvc, json, student.getEmail(), AccountTestSupport.ADMIN_PASSWORD);
        byte[] body = json.writeValueAsBytes(Map.of("email", email("x"), "role", "STUDENT", "preferredLocale", "en"));
        mvc.perform(get("/api/admin/invitations")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/invitations").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        mvc.perform(
            post("/api/admin/invitations")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
        ).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/invitations/1/revoke").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/invitations/1/resend").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
    }

    @Test
    void concurrentAcceptanceOfOneTokenSucceedsExactlyOnce() throws Exception {
        String admin = adminToken();
        String token = tokenOf(invite(admin, email("race"), GlobalRole.STUDENT));
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            byte[] body = registration(token, email("race"));
            results.add(
                pool.submit(() -> {
                    start.await();
                    return mvc
                        .perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                        .andReturn()
                        .getResponse()
                        .getStatus();
                })
            );
        }
        start.countDown();
        int created = 0;
        for (Future<Integer> result : results) {
            int status = result.get(30, TimeUnit.SECONDS);
            if (status == 201) created++;
            else assertTrue(status == 403 || status == 409, "unexpected status " + status);
        }
        pool.shutdownNow();
        assertEquals(1, created);
        Long id = jdbc.queryForObject("select id from jhi_user where lower(email)=?", Long.class, email("race"));
        userIds.add(id);
        assertEquals(1, jdbc.queryForObject("select count(*) from jhi_user where lower(email)=?", Integer.class, email("race")));
    }
}
