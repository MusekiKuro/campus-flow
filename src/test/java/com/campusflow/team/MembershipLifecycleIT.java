package com.campusflow.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.campusflow.IntegrationTest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class MembershipLifecycleIT extends LifecycleTestSupport {

    @Test
    void projectDepartureRequiresManualReassignmentAndRevokesOnlyThatProject() throws Exception {
        Team team = team(true);
        long projectId = project(team, "IN_PROGRESS", true, false);
        long other = project(team, "DRAFT", true, false);
        long taskId = task(projectId, team.member(), "TODO");

        assertThat(leaveProject(team.member(), projectId, team.member().id(), 0)).isEqualTo(409);
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            projectId, team.member().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_history where project_id=? and event_type='MEMBER_REMOVED'",
            projectId)).isZero();

        assertThat(assign(team.leader(), taskId, team.leader().id(), 0)).isEqualTo(200);
        assertThat(leaveProject(team.member(), projectId, team.member().id(), 0)).isEqualTo(204);
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is not null " +
            "and left_by_user_id=?", projectId, team.member().id(), team.member().id())).isEqualTo(1);
        assertThat(version("cf_project", projectId)).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_history where project_id=? and event_type='MEMBER_REMOVED' " +
            "and actor_id=?", projectId, team.member().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, taskId))
            .isEqualTo(team.leader().id());
        assertThat(getProject(team.member(), projectId)).isEqualTo(404);
        assertThat(getProject(team.member(), other)).isEqualTo(200);
        assertThat(leaveProject(team.member(), projectId, team.member().id(), 1)).isEqualTo(404);
    }

    @Test
    void teamDepartureChecksEveryProjectAndRetainsHistoricalMembership() throws Exception {
        Team team = team(true);
        long first = project(team, "DRAFT", true, false);
        long second = project(team, "IN_PROGRESS", true, false);
        long taskId = task(second, team.member(), "IN_PROGRESS");

        assertThat(leaveTeam(team.member(), team.id(), team.member().id(), 0)).isEqualTo(409);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is null",
            team.id(), team.member().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_history where project_id in (?,?) and event_type='MEMBER_REMOVED'",
            first, second)).isZero();

        assertThat(assign(team.leader(), taskId, team.leader().id(), 0)).isEqualTo(200);
        assertThat(leaveTeam(team.member(), team.id(), team.member().id(), 0)).isEqualTo(204);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is not null " +
            "and left_by_user_id=?", team.id(), team.member().id(), team.member().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_member where project_id in (?,?) and user_id=? and left_at is not null",
            first, second, team.member().id())).isEqualTo(2);
        assertThat(count("select count(*) from cf_project_history where project_id in (?,?) and event_type='MEMBER_REMOVED'",
            first, second)).isEqualTo(2);
        assertThat(getProject(team.member(), first)).isEqualTo(404);
        assertThat(getProject(team.member(), second)).isEqualTo(404);
        assertThat(version("cf_team", team.id())).isEqualTo(1);
    }

    @Test
    void transferNeedsExplicitOldLeaderScopeOrReassignment() throws Exception {
        Team team = team(true);
        long first = project(team, "IN_PROGRESS", false, false);
        long second = project(team, "IN_PROGRESS", false, false);
        long taskId = task(first, team.leader(), "TODO");

        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='MEMBER' " +
            "and left_at is null", team.id(), team.successor().id())).isEqualTo(1);
        assertThat(transfer(team.leader(), team.id(), team.successor().id(), 0).getStatus()).isEqualTo(409);
        assertThat(transfer(team.leader(), team.id(), team.admin().id(), 0).getStatus()).isEqualTo(409);
        assertThat(count("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null",
            team.id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=?",
            first, team.leader().id())).isZero();

        assertThat(addMember(team.leader(), first, team.leader().id(), 0)).isEqualTo(201);
        var transferred = transfer(team.leader(), team.id(), team.successor().id(), 0);
        assertThat(transferred.getStatus()).isEqualTo(200);
        assertThat(body(transferred).path("leaderId").asLong()).isEqualTo(team.successor().id());
        assertThat(body(transferred).path("version").asLong()).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null",
            team.id())).isEqualTo(1);
        assertThat(version("cf_team", team.id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is not null", team.id(), team.leader().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='MEMBER' " +
            "and left_at is null", team.id(), team.leader().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='MEMBER' " +
            "and left_at is not null", team.id(), team.successor().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is null", team.id(), team.successor().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            first, team.leader().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            second, team.leader().id())).isZero();
        assertThat(getProject(team.leader(), first)).isEqualTo(200);
        assertThat(getProject(team.leader(), second)).isEqualTo(404);
        assertThat(getProject(team.successor(), first)).isEqualTo(200);
        assertThat(getProject(team.successor(), second)).isEqualTo(200);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, taskId))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForObject("select status from cf_task where id=?", String.class, taskId)).isEqualTo("TODO");
        assertThat(getTask(team.leader(), taskId)).isEqualTo(200);
        assertThat(getTask(team.successor(), taskId)).isEqualTo(200);
        assertThat(taskAction(team.leader(), taskId, "start", 0, null).getStatus()).isEqualTo(200);
        long successorTask = createTask(team.successor(), second, team.successor(), "Created by the current leader");
        assertThat(taskAction(team.successor(), successorTask, "start", 0, null).getStatus()).isEqualTo(200);
        assertThat(getTask(team.successor(), successorTask)).isEqualTo(200);
        assertThat(getTask(team.leader(), successorTask)).isEqualTo(404);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is not null", team.id(), team.leader().id())).isEqualTo(1);
    }

    @Test
    void transferRequiresManualReassignmentInEveryProjectAndPreservesDoneHistory() throws Exception {
        Team team = team(true);
        long first = project(team, "IN_PROGRESS", false, false);
        long second = project(team, "IN_PROGRESS", false, false);
        assertThat(addMember(team.leader(), first, team.successor().id(), 0)).isEqualTo(201);
        assertThat(addMember(team.leader(), second, team.successor().id(), 0)).isEqualTo(201);

        long todo = createTask(team.leader(), first, team.leader(), "Old leader TODO in first project");
        long inProgress = createTask(team.leader(), second, team.leader(), "Old leader work in second project");
        assertThat(taskAction(team.leader(), inProgress, "start", 0, null).getStatus()).isEqualTo(200);
        long done = createTask(team.leader(), second, team.leader(), "Old leader completed work");
        assertThat(taskAction(team.leader(), done, "start", 0, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.leader(), done, "submit-review", 1, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.leader(), done, "approve", 2, null).getStatus()).isEqualTo(200);
        Map<String, Object> doneBefore = jdbc.queryForMap("select * from cf_task where id=?", done);
        List<Map<String, Object>> doneHistoryBefore = jdbc.queryForList(
            "select * from cf_task_history where task_id=? order by id", done);

        assertThat(transfer(team.leader(), team.id(), team.successor().id(), 0).getStatus()).isEqualTo(409);
        assertThat(count("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null",
            team.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, todo))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, inProgress))
            .isEqualTo(team.leader().id());
        assertThat(assign(team.leader(), todo, team.successor().id(), 0)).isEqualTo(200);
        List<Map<String, Object>> todoHistoryAfterReassignment = jdbc.queryForList(
            "select * from cf_task_history where task_id=? order by id", todo);
        List<Map<String, Object>> inProgressHistoryBeforeBlockedTransfer = jdbc.queryForList(
            "select * from cf_task_history where task_id=? order by id", inProgress);
        assertThat(transfer(team.leader(), team.id(), team.successor().id(), 0).getStatus()).isEqualTo(409);
        assertThat(version("cf_team", team.id())).isZero();
        assertThat(count("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null",
            team.id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is not null", team.id(), team.leader().id())).isZero();
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, todo))
            .isEqualTo(team.successor().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, inProgress))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForList("select * from cf_task_history where task_id=? order by id", todo))
            .isEqualTo(todoHistoryAfterReassignment);
        assertThat(jdbc.queryForList("select * from cf_task_history where task_id=? order by id", inProgress))
            .isEqualTo(inProgressHistoryBeforeBlockedTransfer);
        assertThat(assign(team.leader(), inProgress, team.successor().id(), 1)).isEqualTo(200);
        List<Map<String, Object>> todoHistoryBeforeTransfer = jdbc.queryForList(
            "select * from cf_task_history where task_id=? order by id", todo);
        List<Map<String, Object>> inProgressHistoryBeforeTransfer = jdbc.queryForList(
            "select * from cf_task_history where task_id=? order by id", inProgress);

        var transferred = transfer(team.leader(), team.id(), team.successor().id(), 0);
        assertThat(transferred.getStatus()).isEqualTo(200);
        assertThat(body(transferred).path("leaderId").asLong()).isEqualTo(team.successor().id());
        assertThat(count("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null",
            team.id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is not null", team.id(), team.leader().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='MEMBER' " +
            "and left_at is null", team.id(), team.leader().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is null", team.id(), team.successor().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, todo))
            .isEqualTo(team.successor().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, inProgress))
            .isEqualTo(team.successor().id());
        assertThat(jdbc.queryForList("select * from cf_task_history where task_id=? order by id", todo))
            .isEqualTo(todoHistoryBeforeTransfer);
        assertThat(jdbc.queryForList("select * from cf_task_history where task_id=? order by id", inProgress))
            .isEqualTo(inProgressHistoryBeforeTransfer);
        assertThat(jdbc.queryForMap("select * from cf_task where id=?", done)).isEqualTo(doneBefore);
        assertThat(jdbc.queryForList("select * from cf_task_history where task_id=? order by id", done))
            .isEqualTo(doneHistoryBefore);
        assertThat(jdbc.queryForObject("select status from cf_task where id=?", String.class, done)).isEqualTo("DONE");
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, done))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForObject("select created_by_user_id from cf_task where id=?", Long.class, done))
            .isEqualTo(team.leader().id());

        assertThat(getProject(team.leader(), first)).isEqualTo(404);
        assertThat(getProject(team.leader(), second)).isEqualTo(404);
        assertThat(getTask(team.leader(), done)).isEqualTo(404);
        assertThat(getProject(team.successor(), first)).isEqualTo(200);
        assertThat(getProject(team.successor(), second)).isEqualTo(200);
        assertThat(getTask(team.successor(), todo)).isEqualTo(200);
        assertThat(taskAction(team.successor(), todo, "start", 1, null).getStatus()).isEqualTo(200);
    }

    @Test
    void transferWaitsForSubmittedAndReviewProjectsToBeReturned() throws Exception {
        Team team = team(true);
        long submittedProject = project(team, "DRAFT", true, false);
        long reviewProject = project(team, "IN_PROGRESS", true, true);
        completeTaskThroughWorkflow(team, reviewProject, "Final review before leadership transfer");

        var submitted = mvc.perform(post("/api/projects/{id}/actions/submit", submittedProject)
            .header("Authorization", team.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", 0))))
            .andReturn().getResponse();
        assertThat(submitted.getStatus()).isEqualTo(200);
        assertThat(body(submitted).path("status").asText()).isEqualTo("SUBMITTED");
        long submittedVersion = body(submitted).path("version").asLong();

        assertThat(transfer(team.leader(), team.id(), team.successor().id(), 0).getStatus()).isEqualTo(409);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is null", team.id(), team.leader().id())).isEqualTo(1);
        assertThat(version("cf_team", team.id())).isZero();
        var withdrawn = mvc.perform(post("/api/projects/{id}/actions/withdraw", submittedProject)
            .header("Authorization", team.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", submittedVersion))))
            .andReturn().getResponse();
        assertThat(withdrawn.getStatus()).isEqualTo(200);
        assertThat(body(withdrawn).path("status").asText()).isEqualTo("DRAFT");

        var submittedForReview = submitFinalReview(team.leader(), reviewProject, 0);
        assertThat(submittedForReview.getStatus()).isEqualTo(200);
        assertThat(body(submittedForReview).path("status").asText()).isEqualTo("REVIEW");
        long reviewVersion = body(submittedForReview).path("version").asLong();
        assertThat(transfer(team.leader(), team.id(), team.successor().id(), 0).getStatus()).isEqualTo(409);
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, submittedProject))
            .isEqualTo("DRAFT");
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and role='LEADER' " +
            "and left_at is null", team.id(), team.leader().id())).isEqualTo(1);
        assertThat(version("cf_team", team.id())).isZero();

        var returned = mvc.perform(post("/api/projects/{projectId}/final-review/return", reviewProject)
            .header("Authorization", team.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", reviewVersion,
                "reason", "Return the final review before changing project leadership"))))
            .andReturn().getResponse();
        assertThat(returned.getStatus()).isEqualTo(200);
        assertThat(body(returned).path("status").asText()).isEqualTo("IN_PROGRESS");
        var transferred = transfer(team.leader(), team.id(), team.successor().id(), 0);
        assertThat(transferred.getStatus()).isEqualTo(200);
        assertThat(body(transferred).path("leaderId").asLong()).isEqualTo(team.successor().id());
        assertThat(count("select count(*) from cf_team_member where team_id=? and role='LEADER' and left_at is null",
            team.id())).isEqualTo(1);
    }

    @Test
    void submittedProjectFreezesDepartureUntilRealWithdraw() throws Exception {
        Team team = team(true);
        long projectId = project(team, "DRAFT", true, false);
        var submitted = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .post("/api/projects/{id}/actions/submit", projectId).header("Authorization", team.leader().bearer())
            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(java.util.Map.of("expectedVersion", 0))))
            .andReturn().getResponse();
        assertThat(submitted.getStatus()).isEqualTo(200);
        long submittedVersion = body(submitted).path("version").asLong();
        assertThat(leaveProject(team.member(), projectId, team.member().id(), submittedVersion)).isEqualTo(409);
        assertThat(leaveTeam(team.member(), team.id(), team.member().id(), 0)).isEqualTo(409);
        assertThat(count("select count(*) from cf_project_history where project_id=? and event_type='MEMBER_REMOVED'",
            projectId)).isZero();
        var withdrawn = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .post("/api/projects/{id}/actions/withdraw", projectId).header("Authorization", team.leader().bearer())
            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(java.util.Map.of("expectedVersion", submittedVersion))))
            .andReturn().getResponse();
        assertThat(withdrawn.getStatus()).isEqualTo(200);
        assertThat(leaveTeam(team.member(), team.id(), team.member().id(), 0)).isEqualTo(204);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is not null",
            team.id(), team.member().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is not null",
            projectId, team.member().id())).isEqualTo(1);
        assertThat(getProject(team.member(), projectId)).isEqualTo(404);
        assertThat(getProject(team.leader(), projectId)).isEqualTo(200);
    }

    @Test
    void teamDepartureChecksEachProjectIndependentlyAndLeavesUnrelatedMembershipAvailable() throws Exception {
        Team team = team(true);
        long first = project(team, "DRAFT", true, false);
        long second = project(team, "IN_PROGRESS", true, false);
        long todo = createTask(team.member(), first, team.member(), "TODO in first project");
        long inProgress = createTask(team.member(), second, team.member(), "In progress in second project");
        assertThat(taskAction(team.member(), inProgress, "start", 0, null).getStatus()).isEqualTo(200);

        Team unrelated = team(false);
        var join = mvc.perform(post("/api/teams/{teamId}/join-requests", unrelated.id())
            .header("Authorization", team.member().bearer())).andReturn().getResponse();
        assertThat(join.getStatus()).isEqualTo(201);
        var accepted = mvc.perform(post("/api/membership-requests/{id}/decision", body(join).path("id").asLong())
            .header("Authorization", unrelated.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("decision", "ACCEPT", "expectedVersion", 0))))
            .andReturn().getResponse();
        assertThat(accepted.getStatus()).isEqualTo(200);
        long unrelatedProject = project(unrelated, "DRAFT", false, false);
        assertThat(addMember(unrelated.leader(), unrelatedProject, team.member().id(), 0)).isEqualTo(201);

        assertThat(assign(team.leader(), inProgress, team.leader().id(), 1)).isEqualTo(200);
        assertThat(leaveTeam(team.member(), team.id(), team.member().id(), 0)).isEqualTo(409);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, todo))
            .isEqualTo(team.member().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, inProgress))
            .isEqualTo(team.leader().id());
        assertThat(count("select count(*) from cf_project_member where project_id in (?,?) and user_id=? " +
            "and left_at is null", first, second, team.member().id())).isEqualTo(2);
        assertThat(count("select count(*) from cf_project_history where project_id in (?,?) " +
            "and event_type='MEMBER_REMOVED'", first, second)).isZero();

        assertThat(assign(team.leader(), todo, team.leader().id(), 0)).isEqualTo(200);
        assertThat(assign(team.leader(), inProgress, team.member().id(), 2)).isEqualTo(200);
        assertThat(leaveTeam(team.member(), team.id(), team.member().id(), 0)).isEqualTo(409);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, todo))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, inProgress))
            .isEqualTo(team.member().id());
        assertThat(count("select count(*) from cf_project_member where project_id in (?,?) and user_id=? " +
            "and left_at is null", first, second, team.member().id())).isEqualTo(2);

        assertThat(assign(team.leader(), inProgress, team.leader().id(), 3)).isEqualTo(200);
        assertThat(leaveTeam(team.member(), team.id(), team.member().id(), 0)).isEqualTo(204);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, todo))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, inProgress))
            .isEqualTo(team.leader().id());
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is not null",
            team.id(), team.member().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_member where project_id in (?,?) and user_id=? " +
            "and left_at is not null", first, second, team.member().id())).isEqualTo(2);
        assertThat(getProject(team.member(), first)).isEqualTo(404);
        assertThat(getProject(team.member(), second)).isEqualTo(404);
        assertThat(getProject(team.member(), unrelatedProject)).isEqualTo(200);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? and left_at is null",
            unrelated.id(), team.member().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            unrelatedProject, team.member().id())).isEqualTo(1);
    }

    @Test
    void teamDepartureFreezesReviewAndPreservesCompletedArchive() throws Exception {
        Team team = team(true);
        long reviewProject = project(team, "IN_PROGRESS", true, true);
        long reviewTask = completeTaskThroughWorkflow(team, reviewProject, "Final review blocker");
        var review = submitFinalReview(team.leader(), reviewProject, 0);
        assertThat(review.getStatus()).isEqualTo(200);
        assertThat(body(review).path("status").asText()).isEqualTo("REVIEW");
        long reviewVersion = body(review).path("version").asLong();

        long completedProject = project(team, "IN_PROGRESS", true, true);
        long completedTask = completeTaskThroughWorkflow(team, completedProject, "Completed archive task");
        var completedReview = submitFinalReview(team.leader(), completedProject, 0);
        assertThat(completedReview.getStatus()).isEqualTo(200);
        var evaluation = mvc.perform(post("/api/projects/{projectId}/final-review/accept", completedProject)
            .header("Authorization", team.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("ideaScore", 13, "implementationScore", 27, "taskScore", 18,
                "technicalScore", 17, "presentationScore", 14, "feedback", "Accepted after final review",
                "expectedVersion", body(completedReview).path("version").asLong()))))
            .andReturn().getResponse();
        assertThat(evaluation.getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, completedProject))
            .isEqualTo("COMPLETED");

        Map<String, Object> projectBefore = jdbc.queryForMap("select * from cf_project where id=?", completedProject);
        List<Map<String, Object>> projectHistoryBefore = jdbc.queryForList(
            "select * from cf_project_history where project_id=? order by id", completedProject);
        Map<String, Object> taskBefore = jdbc.queryForMap("select * from cf_task where id=?", completedTask);
        List<Map<String, Object>> taskHistoryBefore = jdbc.queryForList(
            "select * from cf_task_history where task_id=? order by id", completedTask);
        List<Map<String, Object>> evaluationBefore = jdbc.queryForList(
            "select * from cf_evaluation where project_id=? order by id", completedProject);
        List<Map<String, Object>> snapshotsBefore = jdbc.queryForList(
            "select * from cf_submission_member_snapshot where project_id=? order by id", completedProject);
        List<Map<String, Object>> reviewSnapshotsBefore = jdbc.queryForList(
            "select * from cf_submission_member_snapshot where project_id=? order by id", reviewProject);
        assertThat(evaluationBefore).hasSize(1);
        assertThat(snapshotsBefore).extracting(row -> row.get("user_id"))
            .contains(team.leader().id(), team.member().id());

        assertThat(leaveTeam(team.member(), team.id(), team.member().id(), 0)).isEqualTo(409);
        assertThat(count("select count(*) from cf_project_member where project_id in (?,?) and user_id=? " +
            "and left_at is null", reviewProject, completedProject, team.member().id())).isEqualTo(2);
        var blankReturn = mvc.perform(post("/api/projects/{projectId}/final-review/return", reviewProject)
            .header("Authorization", team.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", reviewVersion, "reason", " "))))
            .andReturn().getResponse();
        assertThat(blankReturn.getStatus()).isEqualTo(400);
        var returned = mvc.perform(post("/api/projects/{projectId}/final-review/return", reviewProject)
            .header("Authorization", team.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", reviewVersion,
                "reason", "Clarify the final report before resubmission"))))
            .andReturn().getResponse();
        assertThat(returned.getStatus()).isEqualTo(200);
        assertThat(body(returned).path("status").asText()).isEqualTo("IN_PROGRESS");

        assertThat(leaveTeam(team.member(), team.id(), team.member().id(), 0)).isEqualTo(204);
        assertThat(count("select count(*) from cf_team_member where team_id=? and user_id=? " +
            "and left_at is not null and left_by_user_id=?", team.id(), team.member().id(), team.member().id()))
            .isEqualTo(1);
        assertThat(count("select count(*) from cf_project_member where project_id in (?,?) and user_id=? " +
            "and left_at is not null and left_by_user_id=?", reviewProject, completedProject,
            team.member().id(), team.member().id())).isEqualTo(2);
        assertThat(jdbc.queryForMap("select * from cf_project where id=?", completedProject)).isEqualTo(projectBefore);
        assertThat(jdbc.queryForList("select * from cf_project_history where project_id=? order by id", completedProject))
            .isEqualTo(projectHistoryBefore);
        assertThat(jdbc.queryForMap("select * from cf_task where id=?", completedTask)).isEqualTo(taskBefore);
        assertThat(jdbc.queryForList("select * from cf_task_history where task_id=? order by id", completedTask))
            .isEqualTo(taskHistoryBefore);
        assertThat(jdbc.queryForList("select * from cf_evaluation where project_id=? order by id", completedProject))
            .isEqualTo(evaluationBefore);
        assertThat(jdbc.queryForList("select * from cf_submission_member_snapshot where project_id=? order by id", completedProject))
            .isEqualTo(snapshotsBefore);
        assertThat(jdbc.queryForList("select * from cf_submission_member_snapshot where project_id=? order by id", reviewProject))
            .isEqualTo(reviewSnapshotsBefore);
        assertThat(jdbc.queryForObject("select status from cf_task where id=?", String.class, completedTask))
            .isEqualTo("DONE");
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, completedTask))
            .isEqualTo(team.member().id());
        assertThat(jdbc.queryForObject("select created_by_user_id from cf_task where id=?", Long.class, completedTask))
            .isEqualTo(team.member().id());
        assertThat(getProject(team.member(), reviewProject)).isEqualTo(404);
        assertThat(getProject(team.member(), completedProject)).isEqualTo(404);
        assertThat(getProject(team.leader(), completedProject)).isEqualTo(200);
        assertThat(getProject(team.mentor(), completedProject)).isEqualTo(200);
        assertThat(getProject(team.admin(), completedProject)).isEqualTo(200);
        assertThat(count("select count(*) from cf_project_history where project_id=? and event_type='RETURNED'",
            reviewProject)).isEqualTo(1);
        assertThat(getTask(team.member(), completedTask)).isEqualTo(404);
    }

    @Test
    void leaveProjectRequiresManualTaskResolutionAndPreservesDoneHistory() throws Exception {
        Team team = team(true);
        long projectId = project(team, "IN_PROGRESS", true, false);
        long todo = createTask(team.member(), projectId, team.member(), "Todo before departure");
        long inProgress = createTask(team.member(), projectId, team.member(), "Work before departure");
        long review = createTask(team.member(), projectId, team.member(), "Review before departure");
        long done = createTask(team.member(), projectId, team.member(), "Completed before departure");

        assertThat(taskAction(team.member(), inProgress, "start", 0, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.member(), review, "start", 0, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.member(), review, "submit-review", 1, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.member(), done, "start", 0, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.member(), done, "submit-review", 1, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.leader(), done, "approve", 2, null).getStatus()).isEqualTo(200);
        List<Long> doneHistoryBefore = jdbc.queryForList(
            "select id from cf_task_history where task_id=? order by id", Long.class, done);

        assertThat(assign(team.leader(), todo, team.leader().id(), 0)).isEqualTo(200);
        assertThat(assign(team.leader(), inProgress, team.leader().id(), 1)).isEqualTo(200);

        // REVIEW is the sole unfinished task still assigned to the departing member.
        assertThat(leaveProject(team.member(), projectId, team.member().id(), 0)).isEqualTo(409);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, todo))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, inProgress))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, review))
            .isEqualTo(team.member().id());
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            projectId, team.member().id())).isEqualTo(1);

        assertThat(assign(team.leader(), review, team.leader().id(), 2)).isEqualTo(409);
        assertThat(taskAction(team.leader(), review, "return", 2, " ").getStatus()).isEqualTo(400);
        var returned = taskAction(team.leader(), review, "return", 2, "Please revise before reassignment");
        assertThat(returned.getStatus()).isEqualTo(200);
        assertThat(body(returned).path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(assign(team.leader(), review, team.leader().id(), 3)).isEqualTo(200);

        // TODO is now the only unfinished task assigned to the departing member.
        assertThat(assign(team.leader(), todo, team.member().id(), 1)).isEqualTo(200);
        assertThat(leaveProject(team.member(), projectId, team.member().id(), 0)).isEqualTo(409);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, todo))
            .isEqualTo(team.member().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, inProgress))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, review))
            .isEqualTo(team.leader().id());
        assertThat(assign(team.leader(), todo, team.leader().id(), 2)).isEqualTo(200);

        // IN_PROGRESS is now the only unfinished task assigned to the departing member.
        assertThat(assign(team.leader(), inProgress, team.member().id(), 2)).isEqualTo(200);
        assertThat(leaveProject(team.member(), projectId, team.member().id(), 0)).isEqualTo(409);
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, inProgress))
            .isEqualTo(team.member().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, todo))
            .isEqualTo(team.leader().id());
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, review))
            .isEqualTo(team.leader().id());
        assertThat(assign(team.leader(), inProgress, team.leader().id(), 3)).isEqualTo(200);

        assertThat(leaveProject(team.member(), projectId, team.member().id(), 0)).isEqualTo(204);
        assertThat(getProject(team.member(), projectId)).isEqualTo(404);
        assertThat(getTask(team.member(), done)).isEqualTo(404);
        for (long taskId : new long[] {todo, inProgress, review}) {
            assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, taskId))
                .isEqualTo(team.leader().id());
        }
        assertThat(jdbc.queryForObject("select status from cf_task where id=?", String.class, todo)).isEqualTo("TODO");
        assertThat(jdbc.queryForObject("select status from cf_task where id=?", String.class, inProgress))
            .isEqualTo("IN_PROGRESS");
        assertThat(jdbc.queryForObject("select status from cf_task where id=?", String.class, review))
            .isEqualTo("IN_PROGRESS");
        assertThat(jdbc.queryForObject("select status from cf_task where id=?", String.class, done)).isEqualTo("DONE");
        assertThat(jdbc.queryForObject("select assignee_id from cf_task where id=?", Long.class, done))
            .isEqualTo(team.member().id());
        assertThat(jdbc.queryForObject("select created_by_user_id from cf_task where id=?", Long.class, done))
            .isEqualTo(team.member().id());
        assertThat(jdbc.queryForList("select id from cf_task_history where task_id=? order by id", Long.class, done))
            .containsExactlyElementsOf(doneHistoryBefore);
        assertThat(jdbc.queryForList("select event_type from cf_task_history where task_id=? order by id",
            String.class, done)).containsExactly("CREATED", "ASSIGNED", "STATUS_CHANGED", "STATUS_CHANGED", "STATUS_CHANGED");
        assertThat(jdbc.queryForList("select actor_id from cf_task_history where task_id=? order by id",
            Long.class, done)).containsExactly(team.member().id(), team.member().id(), team.member().id(),
                team.member().id(), team.leader().id());
    }

    @Test
    void projectReviewBlocksExitUntilCurrentMentorReturnsItWithReason() throws Exception {
        Team team = team(true);
        long projectId = project(team, "IN_PROGRESS", true, true);
        long done = createTask(team.member(), projectId, team.member(), "Ready for final review");
        assertThat(taskAction(team.member(), done, "start", 0, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.member(), done, "submit-review", 1, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.leader(), done, "approve", 2, null).getStatus()).isEqualTo(200);

        var submitted = mvc.perform(post("/api/projects/{projectId}/final-review/submit", projectId)
            .header("Authorization", team.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", 0))))
            .andReturn().getResponse();
        assertThat(submitted.getStatus()).isEqualTo(200);
        assertThat(body(submitted).path("status").asText()).isEqualTo("REVIEW");
        long reviewVersion = body(submitted).path("version").asLong();

        assertThat(leaveProject(team.member(), projectId, team.member().id(), reviewVersion)).isEqualTo(409);
        assertThat(count("select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
            projectId, team.member().id())).isEqualTo(1);
        assertThat(count("select count(*) from cf_project_history where project_id=? and event_type='MEMBER_REMOVED'",
            projectId)).isZero();
        var blankReturn = mvc.perform(post("/api/projects/{projectId}/final-review/return", projectId)
            .header("Authorization", team.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", reviewVersion, "reason", " "))))
            .andReturn().getResponse();
        assertThat(blankReturn.getStatus()).isEqualTo(400);

        var returned = mvc.perform(post("/api/projects/{projectId}/final-review/return", projectId)
            .header("Authorization", team.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", reviewVersion, "reason", "Update the conclusion"))))
            .andReturn().getResponse();
        assertThat(returned.getStatus()).isEqualTo(200);
        assertThat(body(returned).path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(leaveProject(team.member(), projectId, team.member().id(), body(returned).path("version").asLong()))
            .isEqualTo(204);
        assertThat(getProject(team.member(), projectId)).isEqualTo(404);
        assertThat(jdbc.queryForObject("select status from cf_task where id=?", String.class, done)).isEqualTo("DONE");
    }

    private long createTask(Session actor, long projectId, Session assignee, String title) throws Exception {
        var response = mvc.perform(post("/api/tasks").header("Authorization", actor.bearer())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "projectId", projectId, "title", title, "description", "Created through the task workflow",
                "assigneeId", assignee.id(), "priority", "HIGH", "deadline", "2026-11-30"))))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        return body(response).path("id").asLong();
    }

    private long completeTaskThroughWorkflow(Team team, long projectId, String title) throws Exception {
        long taskId = createTask(team.member(), projectId, team.member(), title);
        assertThat(taskAction(team.member(), taskId, "start", 0, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.member(), taskId, "submit-review", 1, null).getStatus()).isEqualTo(200);
        assertThat(taskAction(team.leader(), taskId, "approve", 2, null).getStatus()).isEqualTo(200);
        return taskId;
    }

    private MockHttpServletResponse submitFinalReview(Session leader, long projectId, long expectedVersion) throws Exception {
        return mvc.perform(post("/api/projects/{projectId}/final-review/submit", projectId)
            .header("Authorization", leader.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", expectedVersion))))
            .andReturn().getResponse();
    }

    private MockHttpServletResponse taskAction(Session actor, long taskId, String action, long version, String reason)
        throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("expectedVersion", version);
        if (reason != null) request.put("reason", reason);
        return mvc.perform(post("/api/tasks/{taskId}/actions/{action}", taskId, action)
            .header("Authorization", actor.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(request))).andReturn().getResponse();
    }

    private int getTask(Session actor, long taskId) throws Exception {
        return mvc.perform(get("/api/tasks/{taskId}", taskId).header("Authorization", actor.bearer()))
            .andReturn().getResponse().getStatus();
    }
}
