package com.campusflow.account;

import com.campusflow.domain.Authority;
import com.campusflow.domain.User;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.AuthorityRepository;
import com.campusflow.repository.UserRepository;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import org.springframework.transaction.support.TransactionTemplate;

final class AccountTestSupport {

    static final String ADMIN_PASSWORD = "cf03-test-admin-password";

    private AccountTestSupport() {}

    static User createUser(
        UserRepository users,
        AuthorityRepository authorities,
        PasswordEncoder passwords,
        String email,
        GlobalRole role,
        boolean enabled
    ) {
        User user = new User();
        user.setLogin("cf03-" + UUID.randomUUID().toString().replace("-", ""));
        user.setPassword(passwords.encode(ADMIN_PASSWORD));
        user.setFirstName("CF-03");
        user.setLastName("Test");
        user.setEmail(email.toLowerCase(java.util.Locale.ROOT));
        user.setLangKey("en");
        user.setActivated(enabled);
        String authorityName = role == GlobalRole.STUDENT ? "ROLE_USER" : "ROLE_" + role.name();
        Authority authority = authorities.findById(authorityName).orElseThrow();
        user.setAuthorities(Set.of(authority));
        return users.saveAndFlush(user);
    }

    static String login(MockMvc mvc, ObjectMapper json, String email, String password) throws Exception {
        var response = mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(java.util.Map.of("email", email, "password", password)))
        ).andReturn().getResponse();
        if (response.getStatus() != 200) throw new AssertionError("Login returned HTTP " + response.getStatus());
        String token = json.readTree(response.getContentAsString()).path("token").asText();
        if (token.isBlank()) throw new AssertionError("Login response did not contain a token");
        return token;
    }

    static byte[] userUpdateJson(ObjectMapper json, String role, boolean enabled, long expectedVersion, String email) throws Exception {
        return json.writeValueAsBytes(java.util.Map.of(
            "firstName", "CF-03", "lastName", "Changed", "email", email,
            "role", role, "preferredLocale", "en", "enabled", enabled, "expectedVersion", expectedVersion
        ));
    }

    static void disableUsers(JdbcTemplate jdbc, TransactionTemplate transactions, List<Long> ids) {
        transactions.executeWithoutResult(status -> {
            for (Long id : ids) {
                jdbc.update("update jhi_user set activated=false where id=?", id);
                jdbc.update("delete from cf_session_record where user_id=?", id);
            }
        });
    }
}
