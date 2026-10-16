package com.campusflow.project;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class ProjectCrudIT {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired PasswordEncoder passwords;
    @Autowired ProjectService projects;
    @Autowired ProjectMembershipService memberships;
    @Autowired InitialReviewService review;
    @Autowired ProjectQueryService query;

    @Test
    void onlyLeaderCreatesAndTeamCannotChange() throws Exception {
        Session leader = session("ROLE_USER");
        Session outsider = session("ROLE_USER");
        long teamId = createTeam(leader);
        long categoryId = tx.execute(s -> jdbc.queryForObject(
            "insert into cf_category(name_kk,name_ru,name_en,active) values ('Санат','Категория','Category',true) returning id", Long.class));
        var request = Map.of("title", "Project", "description", "Description", "teamId", teamId,
            "categoryId", categoryId, "startDate", "2026-10-01", "deadline", "2026-11-01");
        assertThat(mvc.perform(post("/api/projects").header("Authorization", bearer(outsider))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(request)))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        var response = mvc.perform(post("/api/projects").header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(request)))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        var project = json.readTree(response.getContentAsString());
        assertThat(project.path("status").asText()).isEqualTo("DRAFT");
        assertThat(project.path("teamId").asLong()).isEqualTo(teamId);
        assertThat(project.path("mentorId").isMissingNode()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from cf_project_member where project_id=?", Integer.class,
            project.path("id").asLong())).isZero();
    }


    @Test
    void resourceUsesCanonicalProjectShapeAndRejectsUnknownOrStaleWrites() throws Exception {
        Session leader = session("ROLE_USER");
        Session hidden = session("ROLE_USER");
        long team = createTeam(leader);
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var draft = Map.of("title", "Route Project", "description", "Description", "teamId", team,
            "categoryId", category, "startDate", "2026-10-01", "deadline", "2026-11-01");
        var response = mvc.perform(post("/api/projects").header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(draft))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        var body = json.readTree(response.getContentAsString());
        assertThat(body.properties().stream().map(java.util.Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()))
            .containsExactlyInAnyOrder("id", "teamId", "categoryId", "title", "description", "status", "startDate",
                "deadline", "createdByUserId", "problemFlag", "submissionNumber", "version", "createdAt", "updatedAt");
        long id = body.path("id").asLong(), version = body.path("version").asLong();
        assertThat(mvc.perform(get("/api/projects/{id}", id).header("Authorization", bearer(hidden)))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        var update = Map.of("title", "Changed", "description", "Description", "categoryId", category,
            "startDate", "2026-10-01", "deadline", "2026-11-01", "expectedVersion", version);
        assertThat(mvc.perform(put("/api/projects/{id}", id).header("Authorization", bearer(hidden))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update)))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(put("/api/projects/{id}", id).header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("title", "Changed", "description", "Description",
                "categoryId", category, "startDate", "2026-10-01", "deadline", "2026-11-01"))))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        String fractionalVersion = json.writeValueAsString(update).replace("\"expectedVersion\":" + version,
            "\"expectedVersion\":" + version + ".5");
        assertThat(mvc.perform(put("/api/projects/{id}", id).header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(fractionalVersion))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        var withUnknown = new java.util.HashMap<>(update); withUnknown.put("teamId", team);
        assertThat(mvc.perform(put("/api/projects/{id}", id).header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(withUnknown)))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(put("/api/projects/{id}", id).header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update)))
            .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(put("/api/projects/{id}", id).header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update)))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void directMemberAdditionImmediatelyGrantsAccessAndSubmittedFreezesWrites() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long member = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        tx.executeWithoutResult(s -> ProjectTestSupport.teamMember(jdbc, team, member));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, com.campusflow.domain.enumeration.GlobalRole.STUDENT);
        var m = ProjectTestSupport.actor(member, com.campusflow.domain.enumeration.GlobalRole.STUDENT);
        var first = projects.create(l, new ProjectDraft("First", "Description", team, category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1)));
        var second = projects.create(l, new ProjectDraft("Second", "Description", team, category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1)));
        assertThatThrownBy(() -> projects.get(m, first.id())).isInstanceOfSatisfying(
            com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        var added = memberships.addMember(l, first.id(), member, first.version());
        assertThat(added.user().id()).isEqualTo(member);
        assertThat(projects.get(m, first.id()).id()).isEqualTo(first.id());
        assertThat(memberships.members(m, first.id())).hasSize(1);
        assertThatThrownBy(() -> projects.get(m, second.id())).isInstanceOfSatisfying(
            com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        var afterAdd = projects.get(l, first.id());
        var submitted = review.transition(l, first.id(), InitialAction.SUBMIT, afterAdd.version(), null);
        assertThatThrownBy(() -> projects.update(l, first.id(), new ProjectUpdateRequest("Frozen", "Description", category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1), submitted.version())))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThatThrownBy(() -> memberships.addMember(l, first.id(), leader, submitted.version()))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThat(projects.get(l, first.id()).version()).isEqualTo(submitted.version());
        assertThat(projects.history(l, first.id())).extracting(h -> h.eventType().name())
            .containsExactly("CREATED", "MEMBER_ADDED", "SUBMITTED");
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status='REVIEW' where id=?", first.id()));
        assertThatThrownBy(() -> projects.delete(m, first.id(), submitted.version(), null))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class,
                e -> assertThat(e.status().value()).isEqualTo(403));
    }

    @Test
    void adminDeletionRequiresReasonWhileReviewAndCompletedStayReadOnly() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long mentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, com.campusflow.domain.enumeration.GlobalRole.STUDENT);
        var a = ProjectTestSupport.actor(admin, com.campusflow.domain.enumeration.GlobalRole.ADMIN);
        var p = projects.create(l, new ProjectDraft("Review", "Description", team, category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1)));
        p = review.transition(l, p.id(), InitialAction.SUBMIT, p.version(), null);
        long id = p.id(); long version = p.version();
        assertThatThrownBy(() -> projects.delete(a, id, version, null))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(400));
        assertThat(projects.get(l, id).version()).isEqualTo(version);
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status='REVIEW' where id=?", id));
        assertThatThrownBy(() -> projects.delete(a, id, version, "Admin reason"))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThatThrownBy(() -> projects.update(l, id, new ProjectUpdateRequest("No", "Description", category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1), version)))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status='COMPLETED' where id=?", id));
        assertThatThrownBy(() -> review.assignMentor(a, id, new MentorAssignmentRequest(mentor, version)))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThatThrownBy(() -> projects.delete(a, id, version, "Admin reason"))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThat(projects.get(l, id).status()).isEqualTo(com.campusflow.domain.enumeration.ProjectStatus.COMPLETED);
    }

    @Test
    void inactiveCategoryIsRetainedButCannotBeNewlySelectedAndChildDeadlineMustFit() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long oldCategory = tx.execute(s -> ProjectTestSupport.category(jdbc));
        long inactiveCategory = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, com.campusflow.domain.enumeration.GlobalRole.STUDENT);
        var p = projects.create(l, new ProjectDraft("Date", "Description", team, oldCategory,
            java.time.LocalDate.of(2020,1,1), java.time.LocalDate.of(2026,11,1)));
        tx.executeWithoutResult(s -> jdbc.update("update cf_category set active=false where id in (?,?)", oldCategory, inactiveCategory));
        p = projects.update(l, p.id(), new ProjectUpdateRequest("Renamed", "Description", oldCategory,
            java.time.LocalDate.of(2020,1,1), java.time.LocalDate.of(2026,11,1), p.version()));
        long id = p.id(), version = p.version();
        assertThatThrownBy(() -> projects.update(l, id, new ProjectUpdateRequest("No", "Description", inactiveCategory,
            java.time.LocalDate.of(2020,1,1), java.time.LocalDate.of(2026,11,1), version)))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        tx.executeWithoutResult(s -> jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
            "values (?,'Task','Description',?,'TODO','MEDIUM','2026-10-20')", id, leader));
        tx.executeWithoutResult(s -> jdbc.update("insert into cf_milestone(project_id,title,description,status,deadline) " +
            "values (?,'Milestone','Description','NOT_STARTED','2026-10-25')", id));
        assertThatThrownBy(() -> projects.update(l, id, new ProjectUpdateRequest("No", "Description", oldCategory,
            java.time.LocalDate.of(2020,1,1), java.time.LocalDate.of(2026,10,19), version)))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThatThrownBy(() -> projects.update(l, id, new ProjectUpdateRequest("No", "Description", oldCategory,
            java.time.LocalDate.of(2020,1,1), java.time.LocalDate.of(2026,10,24), version)))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThatThrownBy(() -> projects.update(l, id, new ProjectUpdateRequest("No", "Description", oldCategory,
            java.time.LocalDate.of(2026,11,2), java.time.LocalDate.of(2026,11,1), version)))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(400));
    }

    @Test
    void softDeleteClosesMembershipsAndPreservesChildRowsAndHistory() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long member = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        tx.executeWithoutResult(s -> ProjectTestSupport.teamMember(jdbc, team, member));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, com.campusflow.domain.enumeration.GlobalRole.STUDENT);
        var p = projects.create(l, new ProjectDraft("Delete", "Description", team, category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1)));
        memberships.addMember(l, p.id(), member, p.version());
        long task = tx.execute(s -> jdbc.queryForObject("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline,created_by_user_id) " +
            "values (?,'Task','Description',?,'TODO','MEDIUM','2026-10-20',?) returning id", Long.class, p.id(), member, leader));
        long milestone = tx.execute(s -> jdbc.queryForObject("insert into cf_milestone(project_id,title,description,status,deadline,created_by_user_id) " +
            "values (?,'Milestone','Description','NOT_STARTED','2026-10-25',?) returning id", Long.class, p.id(), leader));
        var current = projects.get(l, p.id());
        projects.delete(l, p.id(), current.version(), null);
        assertThat(jdbc.queryForObject("select deleted_at is not null from cf_project where id=?", Boolean.class, p.id())).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from cf_project_member where project_id=? and left_at is null", Integer.class, p.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_task where id=?", Integer.class, task)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_milestone where id=?", Integer.class, milestone)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=?", Integer.class, p.id())).isEqualTo(3);
        assertThatThrownBy(() -> projects.get(l, p.id())).isInstanceOfSatisfying(
            com.campusflow.shared.ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
    }

    @Test
    void invalidProjectPathAndDeleteVersionReturnBadRequest() throws Exception {
        Session leader = session("ROLE_USER");
        long team = createTeam(leader);
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var p = projects.create(ProjectTestSupport.actor(leader.id(), com.campusflow.domain.enumeration.GlobalRole.STUDENT),
            new ProjectDraft("Validation", "Description", team, category,
                java.time.LocalDate.of(2026, 10, 1), java.time.LocalDate.of(2026, 11, 1)));
        for (String version : java.util.List.of("-1", "0.5", "wrong")) {
            assertThat(mvc.perform(delete("/api/projects/{id}", p.id()).header("Authorization", bearer(leader))
                .param("expectedVersion", version)).andReturn().getResponse().getStatus()).isEqualTo(400);
        }
        assertThat(mvc.perform(delete("/api/projects/{id}", p.id()).header("Authorization", bearer(leader)))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(get("/api/projects/0").header("Authorization", bearer(leader)))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(get("/api/projects/0/members").header("Authorization", bearer(leader)))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(post("/api/projects/0/actions/submit").header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON).content("{\"expectedVersion\":0}"))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(projects.get(ProjectTestSupport.actor(leader.id(), com.campusflow.domain.enumeration.GlobalRole.STUDENT),
            p.id()).version()).isEqualTo(p.version());
    }

    @Test
    void visibleWrongActorCannotProbeCandidateExistence() throws Exception {
        Session leader = session("ROLE_USER");
        Session member = session("ROLE_USER");
        Session candidate = session("ROLE_USER");
        Session mentor = session("ROLE_MENTOR");
        Session admin = session("ROLE_ADMIN");
        long team = createTeam(leader);
        tx.executeWithoutResult(s -> ProjectTestSupport.teamMember(jdbc, team, member.id()));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var leaderActor = ProjectTestSupport.actor(leader.id(), com.campusflow.domain.enumeration.GlobalRole.STUDENT);
        var p = projects.create(leaderActor, new ProjectDraft("Permission", "Description", team, category,
            java.time.LocalDate.of(2026, 10, 1), java.time.LocalDate.of(2026, 11, 1)));
        memberships.addMember(leaderActor, p.id(), member.id(), p.version());
        long version = projects.get(leaderActor, p.id()).version();
        for (long target : java.util.List.of(candidate.id(), Long.MAX_VALUE)) {
            var add = Map.of("userId", target, "expectedVersion", version);
            assertThat(mvc.perform(post("/api/projects/{id}/members", p.id()).header("Authorization", bearer(member))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(add)))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
            var assign = Map.of("mentorId", target == candidate.id() ? mentor.id() : Long.MAX_VALUE,
                "expectedVersion", version);
            assertThat(mvc.perform(put("/api/projects/{id}/mentor", p.id()).header("Authorization", bearer(leader))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(assign)))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
        }
        assertThat(mvc.perform(post("/api/projects/{id}/members", p.id()).header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("userId", Long.MAX_VALUE, "expectedVersion", version))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(mvc.perform(put("/api/projects/{id}/mentor", p.id()).header("Authorization", bearer(admin))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("mentorId", Long.MAX_VALUE, "expectedVersion", version))))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        Session outsider = session("ROLE_USER");
        long hiddenTeam = createTeam(outsider);
        var hidden = projects.create(ProjectTestSupport.actor(outsider.id(), com.campusflow.domain.enumeration.GlobalRole.STUDENT),
            new ProjectDraft("Hidden", "Description", hiddenTeam, category,
                java.time.LocalDate.of(2026, 10, 1), java.time.LocalDate.of(2026, 11, 1)));
        for (long target : java.util.List.of(candidate.id(), Long.MAX_VALUE)) {
            assertThat(mvc.perform(post("/api/projects/{id}/members", hidden.id()).header("Authorization", bearer(member))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("userId", target, "expectedVersion", hidden.version()))))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
        }
    }

    @Test
    void memberCandidateRulesDuplicateAndHistoricalRejoinPreserveProjectVersion() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long member = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long blocked = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long foreign = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long mentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long otherTeam = tx.execute(s -> ProjectTestSupport.team(jdbc, foreign));
        tx.executeWithoutResult(s -> {
            ProjectTestSupport.teamMember(jdbc, team, member);
            ProjectTestSupport.teamMember(jdbc, team, blocked);
            jdbc.update("update jhi_user set activated=false where id=?", blocked);
        });
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var actor = ProjectTestSupport.actor(leader, com.campusflow.domain.enumeration.GlobalRole.STUDENT);
        var p = projects.create(actor, new ProjectDraft("Members", "Description", team, category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1)));
        for (long invalid : java.util.List.of(blocked, foreign, mentor, Long.MAX_VALUE)) {
            assertThatThrownBy(() -> memberships.addMember(actor, p.id(), invalid, p.version()))
                .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class,
                    e -> assertThat(e.status().value()).isEqualTo(409));
        }
        assertThat(projects.get(actor, p.id()).version()).isEqualTo(p.version());
        var joined = memberships.addMember(actor, p.id(), member, p.version());
        var afterJoin = projects.get(actor, p.id());
        assertThatThrownBy(() -> memberships.addMember(actor, p.id(), member, afterJoin.version()))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class,
                e -> assertThat(e.status().value()).isEqualTo(409));
        assertThat(projects.get(actor, p.id()).version()).isEqualTo(afterJoin.version());
        assertThat(projects.history(actor, p.id())).extracting(h -> h.eventType().name())
            .containsExactly("CREATED", "MEMBER_ADDED");
        var explicitLeader = memberships.addMember(actor, p.id(), leader, afterJoin.version());
        assertThat(explicitLeader.user().id()).isEqualTo(leader);
        var afterLeader = projects.get(actor, p.id());
        tx.executeWithoutResult(s -> jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=? where id=?",
            leader, joined.id()));
        var rejoined = memberships.addMember(actor, p.id(), member, afterLeader.version());
        assertThat(rejoined.id()).isNotEqualTo(joined.id());
        assertThat(memberships.members(actor, p.id())).extracting(m -> m.user().id())
            .containsExactlyInAnyOrder(leader, member);
        assertThat(projects.history(actor, p.id())).extracting(h -> h.eventType().name())
            .containsExactly("CREATED", "MEMBER_ADDED", "MEMBER_ADDED", "MEMBER_ADDED");
        assertThat(otherTeam).isNotEqualTo(team);
    }

    @Test
    void rejectedReviewAndCompletedFreezeOrdinaryProjectAndMemberWrites() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long member = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long mentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        tx.executeWithoutResult(s -> ProjectTestSupport.teamMember(jdbc, team, member));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, com.campusflow.domain.enumeration.GlobalRole.STUDENT);
        var m = ProjectTestSupport.actor(mentor, com.campusflow.domain.enumeration.GlobalRole.MENTOR);
        var a = ProjectTestSupport.actor(admin, com.campusflow.domain.enumeration.GlobalRole.ADMIN);
        var p = projects.create(l, new ProjectDraft("Freeze", "Description", team, category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1)));
        p = review.assignMentor(a, p.id(), new MentorAssignmentRequest(mentor, p.version()));
        p = review.transition(l, p.id(), InitialAction.SUBMIT, p.version(), null);
        assertFrozen(l, p.id(), category, member, p.version());
        p = review.transition(m, p.id(), InitialAction.REJECT, p.version(), "Revise");
        assertFrozen(l, p.id(), category, member, p.version());
        p = review.transition(l, p.id(), InitialAction.REVISE, p.version(), null);
        p = projects.update(l, p.id(), new ProjectUpdateRequest("Revised", "Description", category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1), p.version()));
        memberships.addMember(l, p.id(), member, p.version());
        p = projects.get(l, p.id());
        long id = p.id(), version = p.version();
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status='REVIEW' where id=?", id));
        assertFrozen(l, id, category, leader, version);
        tx.executeWithoutResult(s -> jdbc.update("update cf_project set status='COMPLETED' where id=?", id));
        assertFrozen(l, id, category, leader, version);
        assertThat(projects.get(l, id).version()).isEqualTo(version);
    }

    private void assertFrozen(com.campusflow.access.Actor leader, long project, long category, long candidate, long version) {
        assertThatThrownBy(() -> projects.update(leader, project, new ProjectUpdateRequest("No", "Description", category,
            java.time.LocalDate.of(2026,10,1), java.time.LocalDate.of(2026,11,1), version)))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class,
                e -> assertThat(e.status().value()).isEqualTo(409));
        assertThatThrownBy(() -> memberships.addMember(leader, project, candidate, version))
            .isInstanceOfSatisfying(com.campusflow.shared.ApiException.class,
                e -> assertThat(e.status().value()).isEqualTo(409));
    }

    long createTeam(Session leader) throws Exception {
        var response = mvc.perform(post("/api/teams").header("Authorization", bearer(leader))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("name", "CF05 " + UUID.randomUUID(), "description", "Team"))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        return json.readTree(response.getContentAsString()).path("id").asLong();
    }

    Session session(String authority) throws Exception {
        String email = "cf05-" + UUID.randomUUID() + "@example.test";
        long id = tx.execute(s -> {
            long created = jdbc.queryForObject(
                "insert into jhi_user(id,login,password_hash,first_name,last_name,email,activated,lang_key,created_by,created_date) " +
                    "values (nextval('sequence_generator'),?,?,?,?,?,true,'en','system',now()) returning id",
                Long.class, "cf-" + UUID.randomUUID(), passwords.encode("cf05-password"), "Project", "Tester", email);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", created, authority);
            return created;
        });
        var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("email", email, "password", "cf05-password"))))
            .andReturn().getResponse();
        assertThat(login.getStatus()).isEqualTo(200);
        return new Session(id, json.readTree(login.getContentAsString()).path("token").asText());
    }

    String bearer(Session session) { return "Bearer " + session.token(); }
    record Session(long id, String token) {}
}
