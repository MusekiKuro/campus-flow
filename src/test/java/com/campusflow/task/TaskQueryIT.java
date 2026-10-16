package com.campusflow.task;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import tools.jackson.databind.JsonNode;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class TaskQueryIT extends TaskTestSupport {
    @Test
    void myTasksCombinesCurrentAssignmentsAndFiltersBeforeCountingAndPagingAcrossProjects() throws Exception {
        Project firstProject = project("IN_PROGRESS");
        Project secondProject = projectInTeam(firstProject, "IN_PROGRESS", true);
        Project hiddenProject = projectInTeam(firstProject, "IN_PROGRESS", false);
        Project otherTeamProject = project("IN_PROGRESS");
        attachMember(otherTeamProject, firstProject.member());

        long first = task(firstProject, firstProject.leader(), firstProject.member(), "TODO", "Equal");
        long second = task(firstProject, firstProject.leader(), firstProject.member(), "TODO", "Equal");
        long third = task(secondProject, secondProject.leader(), secondProject.member(), "TODO", "Zulu");
        task(hiddenProject, hiddenProject.leader(), hiddenProject.member(), "DONE", "Hidden project");
        long otherTeam = task(otherTeamProject, otherTeamProject.leader(), firstProject.member(), "TODO", "Other team");
        long completed = task(firstProject, firstProject.leader(), firstProject.member(), "DONE", "Completed");
        long lowerPriority = task(firstProject, firstProject.leader(), firstProject.member(), "TODO", "Low priority");
        long outsideDeadline = task(secondProject, secondProject.leader(), secondProject.member(), "TODO", "Outside deadline");
        task(firstProject, firstProject.member(), firstProject.leader(), "TODO", "Former assignment");
        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_task set priority='LOW' where id=?", lowerPriority);
            jdbc.update("update cf_task set deadline='2026-12-01' where id=?", outsideDeadline);
        });

        var page0 = mvc.perform(get("/api/my-tasks")
            .param("teamId", String.valueOf(firstProject.teamId()))
            .param("status", "TODO")
            .param("priority", "HIGH")
            .param("deadlineFrom", "2026-11-30")
            .param("deadlineTo", "2026-11-30")
            .param("page", "0").param("size", "2").param("sort", "title,asc")
            .header("Authorization", firstProject.member().bearer())).andReturn().getResponse();
        assertThat(page0.getStatus()).isEqualTo(200);
        assertThat(body(page0).path("totalElements").asInt()).isEqualTo(3);
        assertThat(body(page0).path("totalPages").asInt()).isEqualTo(2);
        assertThat(taskIds(body(page0))).containsExactly(first, second);

        var page1 = mvc.perform(get("/api/my-tasks")
            .param("teamId", String.valueOf(firstProject.teamId()))
            .param("status", "TODO").param("priority", "HIGH")
            .param("deadlineFrom", "2026-11-30").param("deadlineTo", "2026-11-30")
            .param("page", "1").param("size", "2").param("sort", "title,asc")
            .header("Authorization", firstProject.member().bearer())).andReturn().getResponse();
        assertThat(page1.getStatus()).isEqualTo(200);
        assertThat(body(page1).path("totalElements").asInt()).isEqualTo(3);
        assertThat(taskIds(body(page1))).containsExactly(third);

        var projectFilter = mvc.perform(get("/api/my-tasks").param("projectId", String.valueOf(firstProject.id()))
            .param("status", "TODO").param("priority", "HIGH")
            .param("deadlineFrom", "2026-11-30").param("deadlineTo", "2026-11-30")
            .header("Authorization", firstProject.member().bearer())).andReturn().getResponse();
        assertThat(projectFilter.getStatus()).isEqualTo(200);
        assertThat(body(projectFilter).path("totalElements").asInt()).isEqualTo(2);

        var otherTeamFilter = mvc.perform(get("/api/my-tasks").param("teamId", String.valueOf(otherTeamProject.teamId()))
            .param("status", "TODO").param("priority", "HIGH")
            .param("deadlineFrom", "2026-11-30").param("deadlineTo", "2026-11-30")
            .header("Authorization", firstProject.member().bearer())).andReturn().getResponse();
        assertThat(otherTeamFilter.getStatus()).isEqualTo(200);
        assertThat(body(otherTeamFilter).path("totalElements").asInt()).isEqualTo(1);
        assertThat(body(otherTeamFilter).path("content").get(0).path("id").asLong()).isEqualTo(otherTeam);

        var hiddenScope = mvc.perform(get("/api/my-tasks").param("teamId", String.valueOf(firstProject.teamId()))
            .param("status", "DONE").header("Authorization", firstProject.member().bearer())).andReturn().getResponse();
        assertThat(hiddenScope.getStatus()).isEqualTo(200);
        assertThat(body(hiddenScope).path("totalElements").asInt()).isEqualTo(1);
        assertThat(taskIds(body(hiddenScope))).containsExactly(completed);
    }

    @Test
    void myTasksStopShowingHistoricalAssignmentsAfterProjectMembershipIsRevoked() throws Exception {
        Project p = project("IN_PROGRESS");
        long completed = task(p, p.leader(), p.member(), "DONE", "Historical project task");

        var before = mvc.perform(get("/api/my-tasks").param("projectId", String.valueOf(p.id()))
            .param("status", "DONE").header("Authorization", p.member().bearer())).andReturn().getResponse();
        assertThat(before.getStatus()).isEqualTo(200);
        assertThat(body(before).path("totalElements").asInt()).isEqualTo(1);
        assertThat(body(before).path("content").get(0).path("id").asLong()).isEqualTo(completed);

        tx.executeWithoutResult(s -> jdbc.update("update cf_project_member set left_at=now(),left_by_user_id=? " +
            "where project_id=? and user_id=? and left_at is null", p.leader().id(), p.id(), p.member().id()));

        var after = mvc.perform(get("/api/my-tasks").param("projectId", String.valueOf(p.id()))
            .header("Authorization", p.member().bearer())).andReturn().getResponse();
        assertThat(after.getStatus()).isEqualTo(200);
        assertThat(body(after).path("totalElements").asInt()).isZero();
        assertThat(body(after).path("content")).isEmpty();
    }

    @Test
    void leaderReviewQueueSpansOnlyCurrentlyLedTeamsAndDropsFormerLeaderMembership() throws Exception {
        Project firstProject = project("IN_PROGRESS");
        Project secondProject = projectInTeam(firstProject, "IN_PROGRESS", true);
        Project otherTeamProject = project("IN_PROGRESS");
        attachMember(otherTeamProject, firstProject.member());

        long first = task(firstProject, firstProject.leader(), firstProject.member(), "REVIEW", "Needs review");
        long second = task(secondProject, secondProject.leader(), secondProject.member(), "REVIEW", "Needs review");
        task(otherTeamProject, otherTeamProject.leader(), firstProject.member(), "REVIEW", "Other team review");
        task(firstProject, firstProject.leader(), firstProject.member(), "TODO", "Not in review");
        long deleted = task(firstProject, firstProject.leader(), firstProject.member(), "REVIEW", "Deleted review");
        tx.executeWithoutResult(s -> jdbc.update("update cf_task set deleted_at=now(),deleted_by_user_id=?," +
            "deletion_reason='test' where id=?", firstProject.leader().id(), deleted));

        var response = mvc.perform(get("/api/leader/task-reviews").param("page", "0").param("size", "10")
            .param("sort", "title,asc").header("Authorization", firstProject.leader().bearer())).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).path("totalElements").asInt()).isEqualTo(2);
        assertThat(taskIds(body(response))).containsExactly(first, second);

        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_team_member set role='MEMBER' where team_id=? and user_id=? and left_at is null",
                firstProject.teamId(), firstProject.leader().id());
            jdbc.update("update cf_team_member set role='LEADER' where team_id=? and user_id=? and left_at is null",
                firstProject.teamId(), firstProject.member().id());
        });

        var formerLeader = mvc.perform(get("/api/leader/task-reviews")
            .header("Authorization", firstProject.leader().bearer())).andReturn().getResponse();
        assertThat(formerLeader.getStatus()).isEqualTo(200);
        assertThat(body(formerLeader).path("totalElements").asInt()).isZero();

        var currentLeader = mvc.perform(get("/api/leader/task-reviews")
            .header("Authorization", firstProject.member().bearer())).andReturn().getResponse();
        assertThat(currentLeader.getStatus()).isEqualTo(200);
        assertThat(body(currentLeader).path("totalElements").asInt()).isEqualTo(2);

    }

    @Test
    void crossProjectTaskRoutesRejectOutOfRangePagesAndUnknownSorts() throws Exception {
        Project p = project("IN_PROGRESS");
        for (String path : new String[] { "/api/my-tasks", "/api/leader/task-reviews" }) {
            for (String[] parameter : new String[][] { { "page", "-1" }, { "size", "101" }, { "sort", "projectId,asc" } }) {
                var request = get(path).header("Authorization", p.leader().bearer());
                request.param(parameter[0], parameter[1]);
                assertThat(mvc.perform(request).andReturn().getResponse().getStatus()).isEqualTo(400);
            }
        }
    }

    @Test
    void pageFiltersAndTotalShareProjectScopeAndStableSort() throws Exception {
        Project p = project("IN_PROGRESS"), other = project("IN_PROGRESS");
        long a = task(p, p.leader(), p.member(), "TODO", "A");
        long b = task(p, p.leader(), p.member(), "DONE", "B");
        long c = task(p, p.leader(), p.leader(), "TODO", "C");
        task(other, other.leader(), other.leader(), "TODO", "Foreign");
        var first = mvc.perform(get("/api/tasks").param("projectId", String.valueOf(p.id()))
            .param("status", "TODO").param("priority", "HIGH").param("assigneeId", String.valueOf(p.member().id()))
            .param("page", "0").param("size", "1").param("sort", "title,asc")
            .header("Authorization", p.leader().bearer())).andReturn().getResponse();
        assertThat(first.getStatus()).isEqualTo(200);
        var page = body(first);
        assertThat(page.properties().stream().map(Map.Entry::getKey)).containsExactlyInAnyOrder(
            "content", "page", "size", "totalElements", "totalPages");
        assertThat(page.path("totalElements").asInt()).isEqualTo(1);
        assertThat(page.path("content").size()).isEqualTo(1);
        assertThat(page.path("content").get(0).path("id").asLong()).isEqualTo(a);
        var all = mvc.perform(get("/api/tasks").param("projectId", String.valueOf(p.id()))
            .param("sort", "title,desc").header("Authorization", p.member().bearer()))
            .andReturn().getResponse();
        assertThat(all.getStatus()).isEqualTo(200);
        assertThat(body(all).path("totalElements").asInt()).isEqualTo(3);
        assertThat(body(all).path("content").get(0).path("id").asLong()).isEqualTo(c);
        assertThat(body(all).path("content").get(2).path("id").asLong()).isEqualTo(a);
        assertThat(body(all).path("content").get(1).path("id").asLong()).isEqualTo(b);
        assertThat(mvc.perform(get("/api/tasks").param("projectId", String.valueOf(p.id()))
            .header("Authorization", p.outsider().bearer())).andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void queryBoundsDeletedRowsAndOverdueAreDerived() throws Exception {
        Project p = project("IN_PROGRESS");
        long due = task(p, p.leader(), p.member(), "TODO", "Past due");
        long done = task(p, p.leader(), p.member(), "DONE", "Done");
        long deleted = task(p, p.leader(), p.member(), "TODO", "Deleted");
        tx.executeWithoutResult(s -> {
            jdbc.update("update cf_task set deadline='2020-01-01' where id in (?,?)", due, done);
            jdbc.update("update cf_task set deleted_at=now(),deleted_by_user_id=? where id=?", p.leader().id(), deleted);
        });
        var response = mvc.perform(get("/api/tasks").param("projectId", String.valueOf(p.id()))
            .header("Authorization", p.leader().bearer())).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body(response).path("totalElements").asInt()).isEqualTo(2);
        assertThat(mvc.perform(get("/api/tasks/{id}", due).header("Authorization", p.leader().bearer()))
            .andReturn().getResponse().getContentAsString()).contains("\"overdue\":true");
        assertThat(mvc.perform(get("/api/tasks/{id}", done).header("Authorization", p.leader().bearer()))
            .andReturn().getResponse().getContentAsString()).contains("\"overdue\":false");
        assertThat(mvc.perform(get("/api/tasks/{id}", deleted).header("Authorization", p.leader().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(404);
        for (String[] params : new String[][]{{"projectId", "0"}, {"size", "101"}, {"page", "-1"}, {"sort", "createdByUserId,asc"}}) {
            var request = get("/api/tasks").param("projectId", params[0].equals("projectId") ? params[1] : String.valueOf(p.id()))
                .header("Authorization", p.leader().bearer());
            if (!params[0].equals("projectId")) request.param(params[0], params[1]);
            assertThat(mvc.perform(request).andReturn().getResponse().getStatus()).isEqualTo(400);
        }
        assertThat(mvc.perform(get("/api/tasks").header("Authorization", p.leader().bearer()))
            .andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void deadlineBeyondProjectIsRejectedWhilePastDateIsAllowed() throws Exception {
        Project p = project("DRAFT");
        Map<String,Object> future = new java.util.HashMap<>(draft(p.id(), p.leader().id()));
        future.put("deadline", "2027-01-01");
        assertThat(mvc.perform(post("/api/tasks").header("Authorization", p.leader().bearer())
            .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(future)))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        future.put("deadline", "2020-01-01");
        var response = mvc.perform(post("/api/tasks").header("Authorization", p.leader().bearer())
            .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(future)))
            .andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(body(response).path("overdue").asBoolean()).isTrue();
    }

    private Project projectInTeam(Project base, String status, boolean includeMember) {
        long id = tx.execute(s -> {
            long categoryId = jdbc.queryForObject("select category_id from cf_project where id=?", Long.class, base.id());
            long projectId = jdbc.queryForObject("insert into cf_project(team_id,category_id,title,description,status,start_date," +
                "deadline,submission_number,problem_flag,created_by_user_id,updated_by_user_id) " +
                "values (?,?,'Second task project','Description',?,'2026-10-01','2026-12-31',0,false,?,?) returning id",
                Long.class, base.teamId(), categoryId, status, base.leader().id(), base.leader().id());
            if (includeMember) jdbc.update("insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                projectId, base.member().id());
            return projectId;
        });
        return new Project(id, base.teamId(), base.leader(), base.member(), base.outsider());
    }

    private void attachMember(Project project, Session member) {
        tx.executeWithoutResult(s -> {
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())",
                project.teamId(), member.id());
            jdbc.update("insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                project.id(), member.id());
        });
    }

    private List<Long> taskIds(JsonNode response) {
        List<Long> ids = new ArrayList<>();
        response.path("content").forEach(task -> ids.add(task.path("id").asLong()));
        return ids;
    }
}
