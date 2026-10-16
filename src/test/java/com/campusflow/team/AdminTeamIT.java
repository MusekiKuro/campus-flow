package com.campusflow.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.campusflow.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import tools.jackson.databind.JsonNode;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class AdminTeamIT extends LifecycleTestSupport {

    @Test
    void adminListIncludesClosedArchiveButOrdinaryTeamListDoesNot() throws Exception {
        Team archived = team(false);
        Team open = team(false);
        Team deleted = team(false);
        assertThat(closeTeam(archived.admin(), archived.id(), 0).getStatus()).isEqualTo(200);
        assertThat(closeTeam(deleted.admin(), deleted.id(), 0).getStatus()).isEqualTo(200);
        tx.executeWithoutResult(status -> jdbc.update(
            "update cf_team set deleted_at=now(),deleted_by_user_id=?,version=version+1 where id=?",
            deleted.admin().id(), deleted.id()));
        Boolean deletedFixtureVisible = tx.execute(status -> jdbc.queryForObject(
            "select exists(select 1 from cf_team where id=? and deleted_at is not null)", Boolean.class, deleted.id()));
        assertThat(deletedFixtureVisible).isTrue();

        var adminList = mvc.perform(get("/api/admin/teams").header("Authorization", open.admin().bearer()))
            .andReturn().getResponse();
        assertThat(adminList.getStatus()).isEqualTo(200);
        JsonNode adminRows = body(adminList);
        JsonNode closedRow = row(adminRows, archived.id());
        assertThat(closedRow).isNotNull();
        assertThat(closedRow.path("closedAt").asText()).isNotBlank();
        assertThat(closedRow.path("leaderId").isMissingNode()).isTrue();
        assertThat(closedRow.path("memberCount").asInt()).isZero();
        assertThat(row(adminRows, open.id())).isNotNull();
        assertThat(row(adminRows, deleted.id())).isNull();

        var studentList = mvc.perform(get("/api/admin/teams").header("Authorization", open.leader().bearer()))
            .andReturn().getResponse();
        assertThat(studentList.getStatus()).isEqualTo(403);
        var mentorList = mvc.perform(get("/api/admin/teams").header("Authorization", open.mentor().bearer()))
            .andReturn().getResponse();
        assertThat(mentorList.getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/admin/teams")).andReturn().getResponse().getStatus()).isEqualTo(401);

        var ordinaryList = mvc.perform(get("/api/teams").header("Authorization", open.admin().bearer()))
            .andReturn().getResponse();
        assertThat(ordinaryList.getStatus()).isEqualTo(200);
        assertThat(row(body(ordinaryList), archived.id())).isNull();
    }

    @Test
    void adminSearchTreatsPercentAndUnderscoreAsLiteralCharacters() throws Exception {
        Team archived = team(false);
        Team wildcardLookalike = team(false);
        String literalName = "CF08 Admin 100%_Archive";
        String lookalikeName = "CF08 Admin 100XXArchive";
        tx.executeWithoutResult(status -> {
            jdbc.update("update cf_team set name=? where id=?", literalName, archived.id());
            jdbc.update("update cf_team set name=? where id=?", lookalikeName, wildcardLookalike.id());
        });
        String persistedArchivedName = tx.execute(status -> jdbc.queryForObject(
            "select name from cf_team where id=?", String.class, archived.id()));
        assertThat(persistedArchivedName).isEqualTo(literalName);
        String persistedLookalikeName = tx.execute(status -> jdbc.queryForObject(
            "select name from cf_team where id=?", String.class, wildcardLookalike.id()));
        assertThat(persistedLookalikeName).isEqualTo(lookalikeName);
        assertThat(closeTeam(archived.admin(), archived.id(), 0).getStatus()).isEqualTo(200);

        var response = mvc.perform(get("/api/admin/teams").param("search", "100%_archive")
            .header("Authorization", archived.admin().bearer())).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        JsonNode results = body(response);
        assertThat(results.size()).isEqualTo(1);
        assertThat(results.path(0).path("id").asLong()).isEqualTo(archived.id());
        assertThat(results.path(0).path("leaderId").isMissingNode()).isTrue();
    }

    private JsonNode row(JsonNode rows, long teamId) {
        for (JsonNode row : rows) if (row.path("id").asLong() == teamId) return row;
        return null;
    }
}
