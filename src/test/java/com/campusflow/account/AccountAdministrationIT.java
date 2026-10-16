package com.campusflow.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campusflow.IntegrationTest;
import com.campusflow.domain.User;
import com.campusflow.domain.enumeration.GlobalRole;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.campusflow.repository.AuthorityRepository;
import com.campusflow.repository.UserRepository;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class AccountAdministrationIT {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired AuthorityRepository authorities;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;

    private final List<Long> retainedIds = new ArrayList<>();
    private final List<Long> removableIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        AccountTestSupport.disableUsers(jdbc, transactions, removableIds);
        AccountTestSupport.disableUsers(jdbc, transactions, retainedIds);
    }

    @Test
    void registrationCannotChooseRoleAndNormalizesEmailCase() throws Exception {
        String email = uniqueEmail("register");
        Map<String, Object> request = Map.of(
            "firstName", "New", "lastName", "Student", "email", email.toUpperCase(),
            "password", AccountTestSupport.ADMIN_PASSWORD, "preferredLocale", "kk", "role", "ADMIN"
        );
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(request)))
            .andExpect(status().isBadRequest());

        Map<String, Object> valid = Map.of(
            "firstName", "New", "lastName", "Student", "email", email.toUpperCase(),
            "password", AccountTestSupport.ADMIN_PASSWORD, "preferredLocale", "kk"
        );
        MvcResult created = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(valid)))
            .andExpect(status().isCreated()).andReturn();
        JsonNode body = json.readTree(created.getResponse().getContentAsString());
        if (!email.equals(body.path("email").asString()) || !"STUDENT".equals(body.path("role").asString()) || !body.path("enabled").asBoolean()) {
            throw new AssertionError("Registration did not normalize email or apply the fixed STUDENT role");
        }
        Long id = jdbc.queryForObject("select id from jhi_user where lower(email)=lower(?)", Long.class, email);
        removableIds.add(id);
    }

    @Test
    void shortValidEmailsPersistAcrossUserWritePathsAndDuplicateEmailsConflict() throws Exception {
        String adminToken = createAdminAndLogin();

        String registeredEmail = uniqueShortEmail();
        MvcResult registration = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(registration(registeredEmail))))
            .andReturn();
        assertResponse(registration, 201, null);
        removableIds.add(jdbc.queryForObject("select id from jhi_user where lower(email)=lower(?)", Long.class, registeredEmail));

        String managedEmail = uniqueShortEmail();
        MvcResult adminCreate = mvc.perform(post("/api/admin/users").header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                    "firstName", "Short", "lastName", "Admin Create", "email", managedEmail,
                    "password", AccountTestSupport.ADMIN_PASSWORD, "role", "STUDENT", "preferredLocale", "en"
                ))))
            .andReturn();
        assertResponse(adminCreate, 201, null);
        removableIds.add(json.readTree(adminCreate.getResponse().getContentAsString()).path("id").asLong());

        MvcResult duplicateCreate = mvc.perform(post("/api/admin/users").header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                    "firstName", "Duplicate", "lastName", "Email", "email", registeredEmail.toUpperCase(java.util.Locale.ROOT),
                    "password", AccountTestSupport.ADMIN_PASSWORD, "role", "STUDENT", "preferredLocale", "en"
                ))))
            .andReturn();
        assertResponse(duplicateCreate, 409, "state.conflict");

        User profileOwner = createUser(GlobalRole.STUDENT, "short-profile-owner");
        User duplicateProfileOwner = createUser(GlobalRole.STUDENT, "short-profile-conflict");
        String profileToken = AccountTestSupport.login(mvc, json, profileOwner.getEmail(), AccountTestSupport.ADMIN_PASSWORD);
        String duplicateProfileToken = AccountTestSupport.login(mvc, json, duplicateProfileOwner.getEmail(), AccountTestSupport.ADMIN_PASSWORD);
        String profileEmail = uniqueShortEmail();
        MvcResult profileUpdate = mvc.perform(put("/api/account").header("Authorization", bearer(profileToken)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "firstName", "Profile", "lastName", "Updated", "email", profileEmail.toUpperCase(java.util.Locale.ROOT),
                    "preferredLocale", "ru", "expectedVersion", 0
                ))))
            .andReturn();
        assertResponse(profileUpdate, 200, null);
        if (!profileEmail.equals(json.readTree(profileUpdate.getResponse().getContentAsString()).path("email").asString()) ||
            !profileEmail.equals(jdbc.queryForObject("select email from jhi_user where id=?", String.class, profileOwner.getId()))) {
            throw new AssertionError("Profile short email was not normalized and persisted");
        }

        MvcResult duplicateProfile = mvc.perform(put("/api/account").header("Authorization", bearer(duplicateProfileToken)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "firstName", "Duplicate", "lastName", "Profile", "email", profileEmail,
                    "preferredLocale", "en", "expectedVersion", 0
                ))))
            .andReturn();
        assertResponse(duplicateProfile, 409, "state.conflict");

        User adminUpdateOwner = createUser(GlobalRole.STUDENT, "admin-email-owner");
        User duplicateAdminUpdateOwner = createUser(GlobalRole.STUDENT, "admin-email-dup");
        String adminUpdateEmail = uniqueShortEmail();
        MvcResult adminUpdate = mvc.perform(put("/api/admin/users/{id}", adminUpdateOwner.getId())
                .header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "STUDENT", true, 0, adminUpdateEmail.toUpperCase(java.util.Locale.ROOT))))
            .andReturn();
        assertResponse(adminUpdate, 200, null);
        if (!adminUpdateEmail.equals(jdbc.queryForObject("select email from jhi_user where id=?", String.class, adminUpdateOwner.getId()))) {
            throw new AssertionError("Admin update short email was not normalized and persisted");
        }

        MvcResult duplicateAdminUpdate = mvc.perform(put("/api/admin/users/{id}", duplicateAdminUpdateOwner.getId())
                .header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "STUDENT", true, 0, adminUpdateEmail)))
            .andReturn();
        assertResponse(duplicateAdminUpdate, 409, "state.conflict");
    }

    @Test
    void concurrentCaseInsensitiveRegistrationConflictIsReportedWithoutSecondAccount() throws Exception {
        String email = uniqueEmail("duplicate");
        byte[] lowerCase = json.writeValueAsBytes(registration(email));
        byte[] upperCase = json.writeValueAsBytes(registration(email.toUpperCase(java.util.Locale.ROOT)));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        int firstStatus;
        int secondStatus;
        try {
            Future<Integer> first = workers.submit(() -> concurrentRegister(ready, start, lowerCase));
            Future<Integer> second = workers.submit(() -> concurrentRegister(ready, start, upperCase));
            if (!ready.await(10, TimeUnit.SECONDS)) throw new AssertionError("Both registration requests did not reach the start barrier");
            start.countDown();
            firstStatus = first.get(30, TimeUnit.SECONDS);
            secondStatus = second.get(30, TimeUnit.SECONDS);
        } finally {
            start.countDown();
            workers.shutdownNow();
        }
        if (!((firstStatus == 201 && secondStatus == 409) || (firstStatus == 409 && secondStatus == 201))) {
            throw new AssertionError("Concurrent case-insensitive registration returned unexpected status pair: " + firstStatus + ", " + secondStatus);
        }
        Long count = jdbc.queryForObject("select count(*) from jhi_user where lower(email)=lower(?)", Long.class, email);
        if (count == null || count != 1) throw new AssertionError("Case-insensitive registration created an unexpected number of users");
        removableIds.add(jdbc.queryForObject("select id from jhi_user where lower(email)=lower(?)", Long.class, email));
    }

    private int concurrentRegister(CountDownLatch ready, CountDownLatch start, byte[] request) throws Exception {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) throw new AssertionError("Registration start barrier timed out");
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(request))
            .andReturn().getResponse().getStatus();
    }

    @Test
    void adminCreateListSortingAndUnknownSortAreContractBounded() throws Exception {
        String adminToken = createAdminAndLogin();
        long alphaId = createAdminManagedUser(adminToken, "Alpha " + UUID.randomUUID());
        long zuluId = createAdminManagedUser(adminToken, "Zulu " + UUID.randomUUID());

        int pageSize = 100;
        long totalElements = 0;
        int totalPages = 0;
        long alphaSortIndex = -1;
        long zuluSortIndex = -1;
        for (int pageNumber = 0; pageNumber == 0 || pageNumber < totalPages; pageNumber++) {
            JsonNode page = json.readTree(mvc.perform(get("/api/admin/users")
                    .param("page", Integer.toString(pageNumber))
                    .param("size", Integer.toString(pageSize))
                    .param("sort", "firstName,desc")
                    .header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            totalElements = page.path("totalElements").asLong();
            totalPages = page.path("totalPages").asInt();
            JsonNode content = page.path("content");
            int alphaIndex = indexOf(content, alphaId);
            int zuluIndex = indexOf(content, zuluId);
            if (alphaIndex >= 0) alphaSortIndex = (long) pageNumber * pageSize + alphaIndex;
            if (zuluIndex >= 0) zuluSortIndex = (long) pageNumber * pageSize + zuluIndex;
            if (alphaSortIndex >= 0 && zuluSortIndex >= 0) break;
        }
        if (alphaSortIndex < 0 || zuluSortIndex < 0 || zuluSortIndex >= alphaSortIndex) {
            throw new AssertionError("Allow-listed sort did not order users as requested: totalElements=" + totalElements +
                ", totalPages=" + totalPages + ", zuluIndex=" + zuluSortIndex + ", alphaIndex=" + alphaSortIndex);
        }

        MvcResult detail = mvc.perform(get("/api/admin/users/{id}", alphaId).header("Authorization", bearer(adminToken)))
            .andExpect(status().isOk()).andReturn();
        JsonNode detailBody = json.readTree(detail.getResponse().getContentAsString());
        if (detailBody.path("id").asLong() != alphaId || detailBody.has("password") || detailBody.has("passwordHash") ||
            detailBody.has("login") || detailBody.has("authorities")) {
            throw new AssertionError("Admin user detail did not return only the canonical safe user fields");
        }

        mvc.perform(get("/api/admin/users?sort=passwordHash,asc").header("Authorization", bearer(adminToken)))
            .andExpect(status().isBadRequest());
        String noEnabledEmail = uniqueEmail("missing-enabled");
        MvcResult created = mvc.perform(post("/api/admin/users").header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "firstName", "Required", "lastName", "Boolean", "email", noEnabledEmail,
                    "role", "STUDENT", "preferredLocale", "en", "password", AccountTestSupport.ADMIN_PASSWORD
                ))))
            .andExpect(status().isCreated()).andReturn(); // create has no enabled property by contract
        removableIds.add(json.readTree(created.getResponse().getContentAsString()).path("id").asLong());
    }

    @Test
    void currentProfileCannotChangeRoleAndAdminDeletePreservesTheUserRow() throws Exception {
        String adminToken = createAdminAndLogin();
        User student = createUser(GlobalRole.STUDENT, "delete-target");
        String studentToken = AccountTestSupport.login(mvc, json, student.getEmail(), AccountTestSupport.ADMIN_PASSWORD);

        mvc.perform(put("/api/account").header("Authorization", bearer(studentToken)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "firstName", "Student", "lastName", "Profile", "email", student.getEmail(),
                    "preferredLocale", "ru", "expectedVersion", 0, "enabled", false
                ))))
            .andExpect(status().isBadRequest());

        byte[] withoutEnabled = json.writeValueAsBytes(Map.of(
            "firstName", "Changed", "lastName", "Student", "email", student.getEmail(),
            "role", "STUDENT", "preferredLocale", "en", "expectedVersion", 0
        ));
        mvc.perform(put("/api/admin/users/{id}", student.getId()).header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON).content(withoutEnabled))
            .andExpect(status().isBadRequest());

        mvc.perform(delete("/api/admin/users/{id}", student.getId()).header("Authorization", bearer(adminToken)).param("expectedVersion", "0"))
            .andExpect(status().isNoContent());
        var audit = jdbc.queryForMap("select activated,deleted_at,deleted_by_user_id,deletion_reason from jhi_user where id=?", student.getId());
        if ((Boolean) audit.get("activated") || audit.get("deleted_at") == null || audit.get("deleted_by_user_id") == null ||
            !"ADMIN deletion".equals(audit.get("deletion_reason"))) throw new AssertionError("User deletion did not retain its audit row");
        if (jdbc.queryForObject("select count(*) from jhi_user where id=?", Integer.class, student.getId()) != 1) {
            throw new AssertionError("Soft deletion physically removed the user");
        }
        mvc.perform(get("/api/admin/users/{id}", student.getId()).header("Authorization", bearer(adminToken)))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/account").header("Authorization", bearer(studentToken))).andExpect(status().isUnauthorized());
    }

    @Test
    void activeMembershipBlocksRoleChangeAndHistoricalMembershipSurvivesSoftDelete() throws Exception {
        String adminToken = createAdminAndLogin();
        User student = createUser(GlobalRole.STUDENT, "linked-student");
        removableIds.remove(student.getId());
        retainedIds.add(student.getId());
        User teamLeader = createUser(GlobalRole.STUDENT, "membership-leader");
        removableIds.remove(teamLeader.getId());
        retainedIds.add(teamLeader.getId());
        long teamId = transactions.execute(status -> {
            long id = jdbc.queryForObject("insert into cf_team(name,description) values (?,?) returning id", Long.class,
                "CF03 team " + UUID.randomUUID(), "CF03 linked history");
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())", id, student.getId());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", id, teamLeader.getId());
            return id;
        });

        mvc.perform(put("/api/admin/users/{id}", student.getId()).header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "MENTOR", true, 0, student.getEmail())))
            .andExpect(status().isConflict());
        int leftRows = transactions.execute(status -> jdbc.update("update cf_team_member set left_at=joined_at where team_id=? and user_id=?", teamId, student.getId()));
        if (leftRows != 1) throw new AssertionError("Expected to close one team membership but UPDATE affected " + leftRows + " rows");
        int activeTeams = jdbc.queryForObject("select count(*) from cf_team_member where user_id=? and left_at is null", Integer.class, student.getId());
        int activeProjects = jdbc.queryForObject("select count(*) from cf_project_member where user_id=? and left_at is null", Integer.class, student.getId());
        int activeTasks = jdbc.queryForObject(
            "select count(*) from cf_task t join cf_project p on p.id=t.project_id where t.assignee_id=? and t.status<>'DONE' and t.deleted_at is null and p.deleted_at is null and p.status<>'COMPLETED'",
            Integer.class, student.getId()
        );
        if (activeTeams + activeProjects + activeTasks != 0) {
            throw new AssertionError("Fixture still has active links after leaving membership: teams=" + activeTeams + ", projects=" + activeProjects + ", tasks=" + activeTasks);
        }
        MvcResult changeAttempt = mvc.perform(put("/api/admin/users/{id}", student.getId()).header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "MENTOR", true, 0, student.getEmail())))
            .andReturn();
        String changeCode = json.readTree(changeAttempt.getResponse().getContentAsString()).path("code").asString();
        if (changeAttempt.getResponse().getStatus() != 200) {
            throw new AssertionError("Historical-membership role transfer returned HTTP " + changeAttempt.getResponse().getStatus() + " code " + changeCode);
        }
        MvcResult changed = changeAttempt;
        long version = json.readTree(changed.getResponse().getContentAsString()).path("version").asLong();
        mvc.perform(delete("/api/admin/users/{id}", student.getId()).header("Authorization", bearer(adminToken)).param("expectedVersion", Long.toString(version)))
            .andExpect(status().isNoContent());
        if (jdbc.queryForObject("select count(*) from cf_team_member where user_id=? and left_at is not null", Integer.class, student.getId()) != 1) {
            throw new AssertionError("Historical membership was removed with the account");
        }
    }

    @Test
    void linkedMentorCannotChangeRoleOrBeDeletedButCanBeBlockedAndUnlinkedLater() throws Exception {
        String adminToken = createAdminAndLogin();
        User mentor = createUser(GlobalRole.MENTOR, "assigned-mentor");
        User replacementMentor = createUser(GlobalRole.MENTOR, "replacement-mentor");
        User leader = createUser(GlobalRole.STUDENT, "mentor-project-leader");
        long projectId = transactions.execute(status -> {
            long teamId = jdbc.queryForObject("insert into cf_team(name,description) values (?,?) returning id", Long.class,
                "CF03 mentor team " + UUID.randomUUID(), "Assigned unfinished mentor fixture");
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", teamId, leader.getId());
            long categoryId = createCategoryRow();
            return jdbc.queryForObject(
                "insert into cf_project(team_id,category_id,mentor_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                    "values (?,?,?,?,'Description','IN_PROGRESS',current_date,current_date+30,0,false) returning id",
                Long.class, teamId, categoryId, mentor.getId(), "CF03 mentor project " + UUID.randomUUID()
            );
        });

        MvcResult roleChangeBlocked = mvc.perform(put("/api/admin/users/{id}", mentor.getId()).header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "STUDENT", true, 0, mentor.getEmail())))
            .andReturn();
        assertResponse(roleChangeBlocked, 409, "user.linkedMentor");
        MvcResult deleteBlocked = mvc.perform(delete("/api/admin/users/{id}", mentor.getId())
                .header("Authorization", bearer(adminToken)).param("expectedVersion", "0"))
            .andReturn();
        assertResponse(deleteBlocked, 409, "user.linkedMentor");

        MvcResult blocked = mvc.perform(put("/api/admin/users/{id}", mentor.getId()).header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "MENTOR", false, 0, mentor.getEmail())))
            .andReturn();
        assertResponse(blocked, 200, null);
        if (jdbc.queryForObject("select activated from jhi_user where id=?", Boolean.class, mentor.getId()) ||
            jdbc.queryForObject("select mentor_id from cf_project where id=?", Long.class, projectId).longValue() != mentor.getId()) {
            throw new AssertionError("Emergency block removed the mentor assignment or left the account active");
        }

        int reassigned = transactions.execute(status -> jdbc.update("update cf_project set mentor_id=? where id=?", replacementMentor.getId(), projectId));
        if (reassigned != 1) throw new AssertionError("Expected to reassign one unfinished project");
        long blockedVersion = json.readTree(blocked.getResponse().getContentAsString()).path("version").asLong();
        MvcResult transferred = mvc.perform(put("/api/admin/users/{id}", mentor.getId()).header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "STUDENT", false, blockedVersion, mentor.getEmail())))
            .andReturn();
        assertResponse(transferred, 200, null);
        long transferredVersion = json.readTree(transferred.getResponse().getContentAsString()).path("version").asLong();
        mvc.perform(delete("/api/admin/users/{id}", mentor.getId()).header("Authorization", bearer(adminToken))
                .param("expectedVersion", Long.toString(transferredVersion)))
            .andExpect(status().isNoContent());
    }

    @Test
    void doneAssignmentRemainsHistoricalAndDoesNotBlockRoleTransfer() throws Exception {
        String adminToken = createAdminAndLogin();
        User student = createUser(GlobalRole.STUDENT, "done-assignee");
        removableIds.remove(student.getId());
        retainedIds.add(student.getId());
        User teamLeader = createUser(GlobalRole.STUDENT, "done-team-leader");
        removableIds.remove(teamLeader.getId());
        retainedIds.add(teamLeader.getId());
        transactions.execute(status -> {
            long teamId = jdbc.queryForObject("insert into cf_team(name,description) values (?,?) returning id", Long.class,
                "CF03 done team " + UUID.randomUUID(), "Historical done assignment");
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())", teamId, student.getId());
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", teamId, teamLeader.getId());
            long categoryId = createCategoryRow();
            long projectId = jdbc.queryForObject(
                "insert into cf_project(team_id,category_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                    "values (?,?,?,'Description','DRAFT',current_date,current_date+30,0,false) returning id",
                Long.class, teamId, categoryId, "CF03 done project " + UUID.randomUUID()
            );
            jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
                "values (?,?,'Done work',?,'DONE','LOW',current_date+10)", projectId, "CF03 done task " + UUID.randomUUID(), student.getId());
            jdbc.update("update cf_team_member set left_at=joined_at where team_id=? and user_id=?", teamId, student.getId());
            return null;
        });

        mvc.perform(put("/api/admin/users/{id}", student.getId()).header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(AccountTestSupport.userUpdateJson(json, "MENTOR", true, 0, student.getEmail())))
            .andExpect(status().isOk());
        if (jdbc.queryForObject("select count(*) from cf_task where assignee_id=? and status='DONE'", Integer.class, student.getId()) != 1) {
            throw new AssertionError("DONE assignment history was not retained");
        }
    }

    @Test
    void categoryUniquenessVersionsAndUsedCategoryDeletionPreserveLabels() throws Exception {
        String adminToken = createAdminAndLogin();
        JsonNode category = createCategory(adminToken, "CF03 " + UUID.randomUUID());
        long categoryId = category.path("id").asLong();
        User teamLeader = createUser(GlobalRole.STUDENT, "category-team-leader");
        removableIds.remove(teamLeader.getId());
        retainedIds.add(teamLeader.getId());
        long projectId = transactions.execute(status -> {
            long teamId = jdbc.queryForObject("insert into cf_team(name,description) values (?,?) returning id", Long.class,
                "CF03 category team " + UUID.randomUUID(), "Category label fixture");
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", teamId, teamLeader.getId());
            return jdbc.queryForObject(
                "insert into cf_project(team_id,category_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                    "values (?,?,?,'Description','DRAFT',current_date,current_date+30,0,false) returning id",
                Long.class, teamId, categoryId, "CF03 category project " + UUID.randomUUID()
            );
        });

        mvc.perform(delete("/api/categories/{id}", categoryId).header("Authorization", bearer(adminToken))
                .param("expectedVersion", category.path("version").asText()))
            .andExpect(status().isNoContent());
        JsonNode inactive = json.readTree(mvc.perform(get("/api/categories/{id}", categoryId).header("Authorization", bearer(adminToken)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        if (inactive.path("active").asBoolean() || !category.path("nameEn").asString().equals(inactive.path("nameEn").asString()) ||
            jdbc.queryForObject("select category_id from cf_project where id=?", Long.class, projectId) != categoryId) {
            throw new AssertionError("Deleting a used category must only deactivate it and keep its project label");
        }

        JsonNode unused = createCategory(adminToken, "CF03 unused " + UUID.randomUUID());
        mvc.perform(put("/api/categories/{id}", unused.path("id").asLong()).header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                    "nameKk", unused.path("nameKk").asString(), "nameRu", unused.path("nameRu").asString(),
                    "nameEn", unused.path("nameEn").asString(), "active", false, "expectedVersion", -1
                ))))
            .andExpect(status().isBadRequest());
        mvc.perform(delete("/api/categories/{id}", unused.path("id").asLong()).header("Authorization", bearer(adminToken))
                .param("expectedVersion", unused.path("version").asText()))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/categories/{id}", unused.path("id").asLong()).header("Authorization", bearer(adminToken)))
            .andExpect(status().isNotFound());
    }

    @Test
    void categoryNamesAreCaseInsensitiveAndAValidStaleVersionConflicts() throws Exception {
        String adminToken = createAdminAndLogin();
        JsonNode original = createCategory(adminToken, "CF03 CI original " + UUID.randomUUID());
        String duplicateEn = original.path("nameEn").asString().toUpperCase(java.util.Locale.ROOT);
        MvcResult duplicateCreate = mvc.perform(post("/api/categories").header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "nameKk", "CF03 duplicate kk " + UUID.randomUUID(), "nameRu", "CF03 duplicate ru " + UUID.randomUUID(),
                    "nameEn", duplicateEn
                ))))
            .andReturn();
        assertResponse(duplicateCreate, 409, "state.conflict");

        JsonNode updateTarget = createCategory(adminToken, "CF03 CI update " + UUID.randomUUID());
        MvcResult duplicateUpdate = mvc.perform(put("/api/categories/{id}", updateTarget.path("id").asLong())
                .header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "nameKk", updateTarget.path("nameKk").asString(), "nameRu", updateTarget.path("nameRu").asString(),
                    "nameEn", duplicateEn, "active", true, "expectedVersion", updateTarget.path("version").asLong()
                ))))
            .andReturn();
        assertResponse(duplicateUpdate, 409, "state.conflict");

        JsonNode staleTarget = createCategory(adminToken, "CF03 stale " + UUID.randomUUID());
        Map<String, Object> firstUpdate = Map.of(
            "nameKk", staleTarget.path("nameKk").asString(), "nameRu", staleTarget.path("nameRu").asString() + " updated",
            "nameEn", staleTarget.path("nameEn").asString(), "active", true, "expectedVersion", staleTarget.path("version").asLong()
        );
        MvcResult changed = mvc.perform(put("/api/categories/{id}", staleTarget.path("id").asLong()).header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(firstUpdate)))
            .andReturn();
        assertResponse(changed, 200, null);
        MvcResult stale = mvc.perform(put("/api/categories/{id}", staleTarget.path("id").asLong()).header("Authorization", bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(firstUpdate)))
            .andReturn();
        assertResponse(stale, 409, "version.conflict");
    }

    @Test
    void deactivatingCategoryPreservesCompletedProjectReferenceAndLocalizedNames() throws Exception {
        String adminToken = createAdminAndLogin();
        JsonNode category = createCategory(adminToken, "CF03 completed history " + UUID.randomUUID());
        User leader = createUser(GlobalRole.STUDENT, "comp-leader");
        String title = "CF03 completed category project " + UUID.randomUUID();
        long projectId = transactions.execute(status -> {
            long teamId = jdbc.queryForObject("insert into cf_team(name,description) values (?,?) returning id", Long.class,
                "CF03 completed team " + UUID.randomUUID(), "Completed project keeps its category label");
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", teamId, leader.getId());
            return jdbc.queryForObject(
                "insert into cf_project(team_id,category_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                    "values (?,?,?,'Completed project','COMPLETED',current_date,current_date+30,0,false) returning id",
                Long.class, teamId, category.path("id").asLong(), title
            );
        });

        mvc.perform(delete("/api/categories/{id}", category.path("id").asLong()).header("Authorization", bearer(adminToken))
                .param("expectedVersion", category.path("version").asText()))
            .andExpect(status().isNoContent());
        JsonNode inactive = json.readTree(mvc.perform(get("/api/categories/{id}", category.path("id").asLong())
                .header("Authorization", bearer(adminToken)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        Map<String, Object> project = jdbc.queryForMap("select status,category_id,title from cf_project where id=?", projectId);
        if (inactive.path("active").asBoolean() || !category.path("nameKk").asString().equals(inactive.path("nameKk").asString()) ||
            !category.path("nameRu").asString().equals(inactive.path("nameRu").asString()) ||
            !category.path("nameEn").asString().equals(inactive.path("nameEn").asString()) ||
            !"COMPLETED".equals(project.get("status")) || ((Number) project.get("category_id")).longValue() != category.path("id").asLong() ||
            !title.equals(project.get("title"))) {
            throw new AssertionError("Category deactivation changed a completed project's historical label or reference");
        }
    }

    @Test
    void categoryMutationRequiresAdminAndExplicitNullOptionalFieldsAreRejected() throws Exception {
        User student = createUser(GlobalRole.STUDENT, "category-reader");
        String studentToken = AccountTestSupport.login(mvc, json, student.getEmail(), AccountTestSupport.ADMIN_PASSWORD);
        MvcResult denied = mvc.perform(post("/api/categories").header("Authorization", bearer(studentToken)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("nameKk", "K", "nameRu", "R", "nameEn", "E"))))
            .andReturn();
        if (denied.getResponse().getStatus() != 403 ||
            !"action.forbidden".equals(json.readTree(denied.getResponse().getContentAsString()).path("code").asString())) {
            throw new AssertionError("Denied category mutation did not use the canonical forbidden problem");
        }

        String adminToken = createAdminAndLogin();
        String body = "{\"nameKk\":\"Null kk\",\"nameRu\":\"Null ru\",\"nameEn\":\"Null en\",\"descriptionEn\":null}";
        mvc.perform(post("/api/categories").header("Authorization", bearer(adminToken)).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest());
    }

    private String createAdminAndLogin() throws Exception {
        User admin = createUser(GlobalRole.ADMIN, "admin");
        removableIds.remove(admin.getId());
        retainedIds.add(admin.getId());
        return AccountTestSupport.login(mvc, json, admin.getEmail(), AccountTestSupport.ADMIN_PASSWORD);
    }

    private long createAdminManagedUser(String token, String firstName) throws Exception {
        String email = uniqueEmail("managed");
        MvcResult created = mvc.perform(post("/api/admin/users").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "firstName", firstName, "lastName", "Managed", "email", email,
                    "password", AccountTestSupport.ADMIN_PASSWORD, "role", "STUDENT", "preferredLocale", "en"
                ))))
            .andExpect(status().isCreated()).andReturn();
        JsonNode response = json.readTree(created.getResponse().getContentAsString());
        long id = response.path("id").asLong();
        if (response.has("password") || response.has("passwordHash") || response.has("authorities") || response.has("login")) {
            throw new AssertionError("Admin DTO exposed internal credentials or login fields");
        }
        removableIds.add(id);
        return id;
    }

    private User createUser(GlobalRole role, String label) {
        User user = AccountTestSupport.createUser(users, authorities, passwords, uniqueEmail(label), role, true);
        removableIds.add(user.getId());
        return user;
    }

    private JsonNode createCategory(String token, String unique) throws Exception {
        MvcResult response = mvc.perform(post("/api/categories").header("Authorization", bearer(token)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of(
                    "nameKk", unique + " kk", "nameRu", unique + " ru", "nameEn", unique + " en",
                    "descriptionEn", "Existing label"
                ))))
            .andExpect(status().isCreated()).andReturn();
        return json.readTree(response.getResponse().getContentAsString());
    }

    private long createCategoryRow() {
        String suffix = UUID.randomUUID().toString();
        return jdbc.queryForObject("insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id",
            Long.class, "CF03 " + suffix + " kk", "CF03 " + suffix + " ru", "CF03 " + suffix + " en");
    }

    private static Map<String, Object> registration(String email) {
        return Map.of("firstName", "New", "lastName", "Student", "email", email,
            "password", AccountTestSupport.ADMIN_PASSWORD, "preferredLocale", "en");
    }

    private void assertResponse(MvcResult result, int expectedStatus, String code) throws Exception {
        if (result.getResponse().getStatus() != expectedStatus) {
            throw new AssertionError("Expected HTTP " + expectedStatus + " but received " + result.getResponse().getStatus());
        }
        if (code != null && !code.equals(json.readTree(result.getResponse().getContentAsString()).path("code").asString())) {
            throw new AssertionError("API request returned an unexpected problem code");
        }
    }

    private String uniqueShortEmail() {
        String alphabet = "abcdefghijklmnopqrstuvwxyz";
        java.util.Random random = new java.security.SecureRandom();
        for (int attempt = 0; attempt < 100; attempt++) {
            String candidate = alphabet.charAt(random.nextInt(alphabet.length())) + "@" + alphabet.charAt(random.nextInt(alphabet.length()));
            Integer used = jdbc.queryForObject("select count(*) from jhi_user where lower(email)=lower(?)", Integer.class, candidate);
            if (used != null && used == 0) return candidate;
        }
        throw new AssertionError("No unused short email fixture could be selected");
    }

    private static String uniqueEmail(String label) { return "cf03-" + label.replaceAll("[^A-Za-z0-9]", "") + "-" + UUID.randomUUID() + "@example.org"; }
    private static String bearer(String token) { return "Bearer " + token; }

    private static int indexOf(JsonNode nodes, long id) {
        for (int i = 0; i < nodes.size(); i++) if (nodes.get(i).path("id").asLong() == id) return i;
        return -1;
    }
}
