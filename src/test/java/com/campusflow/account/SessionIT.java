package com.campusflow.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campusflow.IntegrationTest;
import com.campusflow.aop.logging.LoggingAspect;
import com.campusflow.domain.User;
import com.campusflow.domain.enumeration.GlobalRole;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.Appender;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.handler.HandlerExceptionResolverComposite;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;
import com.campusflow.repository.AuthorityRepository;
import com.campusflow.repository.UserRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.core.env.Environment;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@Import({ SessionIT.TestClockConfiguration.class, SessionIT.TestLoggingAspectConfiguration.class })
class SessionIT {

    private static final String PASSWORD = AccountTestSupport.ADMIN_PASSWORD;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired UserRepository users;
    @Autowired AuthorityRepository authorities;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired ApplicationContext applicationContext;

    private final List<Long> userIds = new ArrayList<>();
    private Instant now;

    @BeforeEach
    void setUp() {
        now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        clock.set(now);
    }

    @AfterEach
    void tearDown() {
        AccountTestSupport.disableUsers(jdbc, transactions, userIds);
    }

    @Test
    void logoutRevokesOnlyThatSessionAndReplayCannotReuseIt() throws Exception {
        User student = newStudent();
        String first = AccountTestSupport.login(mvc, json, student.getEmail(), PASSWORD);
        String second = AccountTestSupport.login(mvc, json, student.getEmail(), PASSWORD);

        mvc.perform(post("/api/auth/logout").header("Authorization", bearer(first))).andExpect(status().isNoContent());
        mvc.perform(get("/api/account").header("Authorization", bearer(first))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/account").header("Authorization", bearer(second))).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout").header("Authorization", bearer(first))).andExpect(status().isUnauthorized());
    }

    @Test
    void sessionExpiresAtTheExactEightHourBoundary() throws Exception {
        User student = newStudent();
        MvcResult login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("email", student.getEmail(), "password", PASSWORD))))
            .andExpect(status().isOk()).andReturn();
        var body = json.readTree(login.getResponse().getContentAsString());
        String token = body.path("token").asText();
        Instant expiresAt = Instant.parse(body.path("expiresAt").asString());
        if (!expiresAt.equals(now.plusSeconds(8 * 60 * 60L))) throw new AssertionError("Session did not expire exactly eight hours after issuance");

        clock.set(expiresAt.minusNanos(1));
        mvc.perform(get("/api/account").header("Authorization", bearer(token))).andExpect(status().isOk());
        clock.set(expiresAt);
        mvc.perform(get("/api/account").header("Authorization", bearer(token))).andExpect(status().isUnauthorized());
    }

    @Test
    void currentRoleAndBlockedStateAreReadFromTheDatabaseForAnExistingToken() throws Exception {
        User administrator = newUser("cf03-admin-" + UUID.randomUUID() + "@example.org", GlobalRole.ADMIN, true);
        User student = newStudent();
        String adminToken = AccountTestSupport.login(mvc, json, administrator.getEmail(), AccountTestSupport.ADMIN_PASSWORD);
        String studentToken = AccountTestSupport.login(mvc, json, student.getEmail(), PASSWORD);

        var current = mvc.perform(get("/api/account").header("Authorization", bearer(studentToken)))
            .andExpect(status().isOk()).andReturn();
        long version = json.readTree(current.getResponse().getContentAsString()).path("version").asLong();
        mvc.perform(put("/api/admin/users/{id}", student.getId())
                .header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "MENTOR", true, version, student.getEmail())))
            .andExpect(status().isOk());

        var afterRoleChange = mvc.perform(get("/api/account").header("Authorization", bearer(studentToken)))
            .andExpect(status().isOk()).andReturn();
        if (!"MENTOR".equals(json.readTree(afterRoleChange.getResponse().getContentAsString()).path("role").asString())) {
            throw new AssertionError("Existing token did not use the current database role");
        }
        mvc.perform(get("/api/admin/users").header("Authorization", bearer(studentToken))).andExpect(status().isForbidden());

        var changed = json.readTree(afterRoleChange.getResponse().getContentAsString());
        mvc.perform(put("/api/admin/users/{id}", student.getId())
                .header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "MENTOR", false, changed.path("version").asLong(), student.getEmail())))
            .andExpect(status().isOk());
        mvc.perform(get("/api/account").header("Authorization", bearer(studentToken))).andExpect(status().isUnauthorized());
    }

    @Test
    void passwordBoundariesUseUtf8BytesBeforeBcrypt() throws Exception {
        assertRegistrationPassword("A".repeat(72), 201);
        assertRegistrationPassword("B".repeat(73), 400);
        assertRegistrationPassword("Қ".repeat(36), 201);
        assertRegistrationPassword("Қ".repeat(37), 400);
    }

    @Test
    void whitespacePasswordsRemainUntrimmedAcrossRegistrationLoginAndAdminCreate() throws Exception {
        String whitespacePassword = "    ";
        String email = "cf03-spaces-" + UUID.randomUUID() + "@example.org";
        MvcResult registration = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "firstName", "Space", "lastName", "Password", "email", email,
                    "password", whitespacePassword, "preferredLocale", "en"
                ))))
            .andReturn();
        if (registration.getResponse().getStatus() != 201) throw new AssertionError("Registration rejected a supported whitespace password");
        Long registeredId = jdbc.queryForObject("select id from jhi_user where lower(email)=lower(?)", Long.class, email);
        userIds.add(registeredId);
        String registeredHash = jdbc.queryForObject("select password_hash from jhi_user where id=?", String.class, registeredId);
        if (!passwords.matches(whitespacePassword, registeredHash) || passwords.matches("   ", registeredHash)) {
            throw new AssertionError("Registration changed the whitespace password before BCrypt");
        }
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("email", email, "password", whitespacePassword))))
            .andExpect(status().isOk());

        User administrator = newUser("cf03-space-admin-" + UUID.randomUUID() + "@example.org", GlobalRole.ADMIN, true);
        String adminToken = AccountTestSupport.login(mvc, json, administrator.getEmail(), PASSWORD);
        String managedEmail = "cf03-managed-spaces-" + UUID.randomUUID() + "@example.org";
        MvcResult managed = mvc.perform(post("/api/admin/users").header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                    "firstName", "Managed", "lastName", "Spaces", "email", managedEmail,
                    "password", whitespacePassword, "role", "STUDENT", "preferredLocale", "en"
                ))))
            .andReturn();
        if (managed.getResponse().getStatus() != 201) throw new AssertionError("Admin create rejected a supported whitespace password");
        long managedId = json.readTree(managed.getResponse().getContentAsString()).path("id").asLong();
        userIds.add(managedId);
        String managedHash = jdbc.queryForObject("select password_hash from jhi_user where id=?", String.class, managedId);
        if (!passwords.matches(whitespacePassword, managedHash) || passwords.matches("   ", managedHash)) {
            throw new AssertionError("Admin create changed the whitespace password before BCrypt");
        }
    }

    @Test
    void registrationAndProfileRejectPrivilegeFieldsAndInvalidVersions() throws Exception {
        String email = "cf03-allowlist-" + UUID.randomUUID() + "@example.org";
        byte[] registration = json.writeValueAsBytes(Map.of(
            "firstName", "Only", "lastName", "Student", "email", email,
            "password", PASSWORD, "preferredLocale", "en", "enabled", true
        ));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(registration))
            .andExpect(status().isBadRequest());

        User student = newStudent();
        String token = AccountTestSupport.login(mvc, json, student.getEmail(), PASSWORD);
        mvc.perform(put("/api/account").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "firstName", "Changed", "lastName", "Student", "email", student.getEmail(),
                    "preferredLocale", "en", "expectedVersion", 0, "role", "ADMIN"
                ))))
            .andExpect(status().isBadRequest());
        mvc.perform(put("/api/account").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "firstName", "Changed", "lastName", "Student", "email", student.getEmail(),
                    "preferredLocale", "en", "expectedVersion", -1
                ))))
            .andExpect(status().isBadRequest());
    }

    @Test
    void removedLegacyAuthenticationAndPublicUserRoutesCannotBypassTheCanonicalApi() throws Exception {
        User student = newStudent();
        String token = AccountTestSupport.login(mvc, json, student.getEmail(), PASSWORD);
        mvc.perform(post("/api/authenticate").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", student.getEmail(), "password", PASSWORD, "rememberMe", true))))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/users").header("Authorization", bearer(token))).andExpect(status().isNotFound());
        mvc.perform(post("/api/register").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("login", "legacy", "email", "legacy@example.org", "password", PASSWORD))))
            .andExpect(status().isNotFound());
    }

    @Test
    void authenticationFailuresUseTheCanonicalProblemShape() throws Exception {
        MvcResult unauthenticated = mvc.perform(get("/api/account")).andReturn();
        if (unauthenticated.getResponse().getStatus() != 401 ||
            !"session.invalid".equals(json.readTree(unauthenticated.getResponse().getContentAsString()).path("code").asString())) {
            throw new AssertionError("Unauthenticated API response did not use the canonical session problem");
        }
        MvcResult invalidToken = mvc.perform(get("/api/account").header("Authorization", "Bearer invalid-session-marker"))
            .andReturn();
        String invalidCode = json.readTree(invalidToken.getResponse().getContentAsString()).path("code").asString();
        if (invalidToken.getResponse().getStatus() != 401 ||
            !"session.invalid".equals(invalidCode)) {
            throw new AssertionError("Invalid-session response used HTTP " + invalidToken.getResponse().getStatus() + " and code " + invalidCode);
        }
    }

    @Test
    void wrongAndUnknownLoginCredentialsUseTheCanonicalUnauthorizedProblem() throws Exception {
        User student = newStudent();
        MvcResult wrongPassword = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("email", student.getEmail(), "password", "different-password"))))
            .andReturn();
        assertProblemStatus(wrongPassword, 401, "session.invalid", null);

        MvcResult unknownEmail = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("email", "missing-" + UUID.randomUUID() + "@example.org", "password", PASSWORD))))
            .andReturn();
        assertProblemStatus(unknownEmail, 401, "session.invalid", null);
        int sessions = jdbc.queryForObject("select count(*) from cf_session_record where user_id=?", Integer.class, student.getId());
        if (sessions != 0) throw new AssertionError("Failed login created a server session");
    }

    @Test
    void accountDebugLoggingRedactsResolverSecretsAndKeepsOrdinaryDiagnostics() throws Exception {
        User student = newStudent();
        User administrator = newUser("cf03-debug-admin-" + UUID.randomUUID() + "@example.org", GlobalRole.ADMIN, true);
        String adminToken = AccountTestSupport.login(mvc, json, administrator.getEmail(), PASSWORD);
        String studentToken = AccountTestSupport.login(mvc, json, student.getEmail(), PASSWORD);
        HandlerExceptionResolver configured = applicationContext.getBean("handlerExceptionResolver", HandlerExceptionResolver.class);
        if (!(configured instanceof HandlerExceptionResolverComposite composite)) {
            throw new AssertionError("Spring MVC did not expose its configured exception resolver chain");
        }
        ExceptionHandlerExceptionResolver runtimeResolver = composite.getExceptionResolvers().stream()
            .filter(ExceptionHandlerExceptionResolver.class::isInstance)
            .map(ExceptionHandlerExceptionResolver.class::cast)
            .findFirst()
            .orElseThrow(() -> new AssertionError("Spring MVC exception handler resolver was not registered"));
        Logger rootLogger = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        List<Logger> loggers = new ArrayList<>(List.of(
            rootLogger,
            (Logger) LoggerFactory.getLogger(ExceptionHandlerExceptionResolver.class),
            (Logger) LoggerFactory.getLogger(runtimeResolver.getClass()),
            (Logger) LoggerFactory.getLogger(SessionService.class),
            (Logger) LoggerFactory.getLogger(SessionResource.class),
            (Logger) LoggerFactory.getLogger(UserAdministrationService.class),
            (Logger) LoggerFactory.getLogger(UserAdministrationResource.class)
        ));
        List<String> secrets = new ArrayList<>(List.of(PASSWORD, adminToken, studentToken));
        try (DebugLogCapture capture = new DebugLogCapture(loggers)) {
            String oversizedPassword = "P".repeat(101);
            String tooShortPassword = "\u2603\u2728";
            String byteLimitPassword = "Q".repeat(73);
            secrets.add(oversizedPassword);
            secrets.add(tooShortPassword);
            secrets.add(byteLimitPassword);
            for (CredentialEndpoint endpoint : CredentialEndpoint.values()) {
                MvcResult oversized = credentialRequest(endpoint, adminToken, CredentialBody.OVERSIZED, oversizedPassword);
                assertProblem(oversized, "request.validation", "password");

                MvcResult tooShort = credentialRequest(endpoint, adminToken, CredentialBody.SHORT, tooShortPassword);
                assertProblem(tooShort, "request.validation", "password");

                String malformedSecret = "cf03_unquoted_secret_" + UUID.randomUUID().toString().replace("-", "");
                secrets.add(malformedSecret);
                MvcResult malformed = credentialRequest(endpoint, adminToken, CredentialBody.MALFORMED, malformedSecret);
                assertProblem(malformed, "request.invalid", null);

                for (CredentialBody missingValue : List.of(CredentialBody.MISSING, CredentialBody.NULL)) {
                    MvcResult invalid = credentialRequest(endpoint, adminToken, missingValue, null);
                    if (invalid.getResponse().getStatus() != 400) {
                        throw new AssertionError("Credential endpoint accepted a missing or null password");
                    }
                }

                String wrongTypeSecret = "cf03_wrong_type_secret_" + UUID.randomUUID().toString().replace("-", "");
                secrets.add(wrongTypeSecret);
                MvcResult wrongType = credentialRequest(endpoint, adminToken, CredentialBody.WRONG_TYPE, wrongTypeSecret);
                assertProblem(wrongType, "request.invalid", null);
            }

            Map<String, Object> oversizedForService = new java.util.LinkedHashMap<>(credentialFields(CredentialEndpoint.REGISTER));
            oversizedForService.put("password", byteLimitPassword);
            MvcResult policyRejected = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(oversizedForService)))
                .andReturn();
            if (policyRejected.getResponse().getStatus() != 400) throw new AssertionError("BCrypt byte-limit validation returned an unexpected status");

            MvcResult successfulLogin = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(Map.of("email", student.getEmail(), "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
            String loginToken = json.readTree(successfulLogin.getResponse().getContentAsString()).path("token").asString();
            if (loginToken.isBlank()) throw new AssertionError("Successful login omitted its session token");
            secrets.add(loginToken);
            mvc.perform(get("/api/account").header("Authorization", bearer(studentToken))).andExpect(status().isOk());

            MvcResult ordinaryValidation = mvc.perform(post("/api/categories").header("Authorization", bearer(adminToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"nameKk\":\"\",\"nameRu\":\"Category ru\",\"nameEn\":\"Category en\"}"))
                .andReturn();
            assertProblem(ordinaryValidation, "request.validation", "nameKk");

            if (capture.containsAny(secrets)) throw new AssertionError("DEBUG logging exposed credential material");
            if (!capture.hasSafeResolverDiagnostic(runtimeResolver.getClass().getName(), "MethodArgumentNotValidException")) {
                throw new AssertionError("Non-credential route lost ordinary resolver diagnostics");
            }
            if (!capture.hasFormattedMessage("Enter: login()") || !capture.hasFormattedMessage("Enter: register()")) {
                throw new AssertionError("Active account DEBUG aspect did not emit safe exercised events");
            }
        }
    }

    private MvcResult credentialRequest(CredentialEndpoint endpoint, String adminToken, CredentialBody kind, String value) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>(credentialFields(endpoint));
        if (kind == CredentialBody.OVERSIZED || kind == CredentialBody.SHORT) body.put("password", value);
        if (kind == CredentialBody.NULL) body.put("password", null);
        if (kind == CredentialBody.WRONG_TYPE) body.put("password", Map.of("marker", value));
        String content;
        if (kind == CredentialBody.MALFORMED) {
            content = json.writeValueAsString(body).replaceFirst("}$", "") + ",\"password\":" + value + "}";
        } else {
            if (kind == CredentialBody.MISSING) body.remove("password");
            content = json.writeValueAsString(body);
        }
        var request = post(endpoint.path).contentType(MediaType.APPLICATION_JSON).content(content);
        if (endpoint == CredentialEndpoint.ADMIN_CREATE) request.header("Authorization", bearer(adminToken));
        return mvc.perform(request).andReturn();
    }

    private static Map<String, Object> credentialFields(CredentialEndpoint endpoint) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        if (endpoint != CredentialEndpoint.LOGIN) {
            body.put("firstName", "Invalid");
            body.put("lastName", "Credential");
        }
        body.put("email", "cf03-debug-" + UUID.randomUUID() + "@example.org");
        if (endpoint != CredentialEndpoint.LOGIN) body.put("preferredLocale", "en");
        if (endpoint == CredentialEndpoint.ADMIN_CREATE) body.put("role", "STUDENT");
        return body;
    }

    private void assertProblem(MvcResult result, String code, String field) throws Exception {
        assertProblemStatus(result, 400, code, field);
    }

    private void assertProblemStatus(MvcResult result, int expectedStatus, String code, String field) throws Exception {
        if (result.getResponse().getStatus() != expectedStatus) throw new AssertionError("API request returned an unexpected status");
        var problem = json.readTree(result.getResponse().getContentAsString());
        if (!code.equals(problem.path("code").asString())) throw new AssertionError("API request used an unexpected problem code");
        if (field != null) {
            boolean hasField = false;
            for (var error : problem.path("fieldErrors")) hasField |= field.equals(error.path("field").asString());
            if (!hasField) throw new AssertionError("Credential validation omitted the expected field error");
        }
    }

    private void assertRegistrationPassword(String password, int expectedStatus) throws Exception {
        String email = "cf03-password-" + UUID.randomUUID() + "@example.org";
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "firstName", "Byte", "lastName", "Boundary", "email", email,
                    "password", password, "preferredLocale", "en"
                ))))
            .andExpect(status().is(expectedStatus));
        jdbc.query("select id from jhi_user where lower(email)=lower(?)", rs -> {
            if (rs.next()) userIds.add(rs.getLong(1));
        }, email);
    }

    private User newStudent() {
        return newUser("cf03-student-" + UUID.randomUUID() + "@example.org", GlobalRole.STUDENT, true);
    }

    private User newUser(String email, GlobalRole role, boolean enabled) {
        User user = AccountTestSupport.createUser(users, authorities, passwords, email, role, enabled);
        userIds.add(user.getId());
        return user;
    }

    private static String bearer(String token) { return "Bearer " + token; }

    private enum CredentialEndpoint {
        REGISTER("/api/auth/register"), LOGIN("/api/auth/login"), ADMIN_CREATE("/api/admin/users");
        private final String path;
        CredentialEndpoint(String path) { this.path = path; }
    }

    private enum CredentialBody { OVERSIZED, SHORT, MALFORMED, MISSING, NULL, WRONG_TYPE }

    private static final class DebugLogCapture implements AutoCloseable {
        private final Map<Logger, Level> levels = new IdentityHashMap<>();
        private final Map<Logger, List<Appender<ILoggingEvent>>> previousAppenders = new IdentityHashMap<>();
        private final Map<Logger, Boolean> additive = new IdentityHashMap<>();
        private final Map<Logger, ListAppender<ILoggingEvent>> captures = new IdentityHashMap<>();

        DebugLogCapture(List<Logger> requested) {
            LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
            Set<Logger> hierarchy = new LinkedHashSet<>();
            for (Logger logger : requested) {
                hierarchy.add(logger);
                String parentName = logger.getName();
                while (parentName.contains(".")) {
                    parentName = parentName.substring(0, parentName.lastIndexOf('.'));
                    hierarchy.add(context.getLogger(parentName));
                }
                hierarchy.add(context.getLogger(Logger.ROOT_LOGGER_NAME));
            }
            for (Logger logger : hierarchy) {
                levels.put(logger, logger.getLevel());
                additive.put(logger, logger.isAdditive());
                List<Appender<ILoggingEvent>> old = new ArrayList<>();
                logger.iteratorForAppenders().forEachRemaining(old::add);
                previousAppenders.put(logger, old);
                old.forEach(logger::detachAppender);
            }
            for (Logger logger : new LinkedHashSet<>(requested)) {
                if (!Logger.ROOT_LOGGER_NAME.equals(logger.getName())) logger.setLevel(Level.DEBUG);
                ListAppender<ILoggingEvent> appender = new ListAppender<>();
                appender.setContext(context);
                appender.start();
                logger.addAppender(appender);
                captures.put(logger, appender);
            }
        }

        boolean containsAny(List<String> secrets) {
            for (ListAppender<ILoggingEvent> appender : captures.values()) {
                for (ILoggingEvent event : appender.list) {
                    String formatted = event.getFormattedMessage();
                    String throwable = event.getThrowableProxy() == null ? "" : ThrowableProxyUtil.asString(event.getThrowableProxy());
                    for (String secret : secrets) if (formatted.contains(secret) || throwable.contains(secret)) return true;
                }
            }
            return false;
        }

        boolean hasFormattedMessage(String expected) {
            return captures.values().stream().flatMap(appender -> appender.list.stream())
                .anyMatch(event -> event.getFormattedMessage().contains(expected));
        }

        boolean hasSafeResolverDiagnostic(String loggerName, String expected) {
            ListAppender<ILoggingEvent> appender = captures.entrySet().stream()
                .filter(entry -> entry.getKey().getName().equals(loggerName))
                .map(Map.Entry::getValue).findFirst().orElse(null);
            return appender != null && appender.list.stream().anyMatch(event -> event.getFormattedMessage().contains(expected));
        }

        @Override public void close() {
            for (var entry : captures.entrySet()) {
                entry.getKey().detachAppender(entry.getValue());
                entry.getValue().stop();
            }
            for (var entry : previousAppenders.entrySet()) {
                Logger logger = entry.getKey();
                logger.setLevel(levels.get(logger));
                logger.setAdditive(additive.get(logger));
                entry.getValue().forEach(logger::addAppender);
            }
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfiguration {
        @Bean @Primary MutableClock mutableTestClock() { return new MutableClock(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableAspectJAutoProxy
    static class TestLoggingAspectConfiguration {
        @Bean LoggingAspect cf03TestLoggingAspect(Environment environment) { return new LoggingAspect(environment); }
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> instant = new AtomicReference<>(Instant.now());
        void set(Instant value) { instant.set(value); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant.get(); }
    }
}
