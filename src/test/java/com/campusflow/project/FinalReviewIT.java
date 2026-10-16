package com.campusflow.project;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.campusflow.IntegrationTest;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class FinalReviewIT extends FinalReviewTestSupport {
    @Test
    void submissionHasExactlyThreeConditionsAndPreservesTwoHistoricalCompositions() throws Exception {
        Fixture f = startedProject(true);
        var empty = mvc.perform(get("/api/projects/{id}/readiness", f.id()).header("Authorization", f.leader().bearer()))
            .andReturn().getResponse();
        assertThat(empty.getStatus()).isEqualTo(200);
        assertThat(body(empty).properties().stream().map(Map.Entry::getKey)).containsExactlyInAnyOrder(
            "taskCount", "allTasksDone", "allMilestonesCompleted");
        assertThat(body(empty).path("taskCount").asInt()).isZero();
        assertThat(body(empty).path("allMilestonesCompleted").asBoolean()).isTrue();
        assertThat(submit(f, version(f)).getStatus()).isEqualTo(409);
        assertThat(count("cf_submission_member_snapshot", f.id())).isZero();

        long task = task(f, "TODO");
        assertThat(body(mvc.perform(get("/api/projects/{id}/readiness", f.id())
            .header("Authorization", f.leader().bearer())).andReturn().getResponse()).path("allTasksDone").asBoolean()).isFalse();
        assertThat(submit(f, version(f)).getStatus()).isEqualTo(409);
        tx.executeWithoutResult(s -> jdbc.update("update cf_task set status='DONE' where id=?", task));
        long milestone = milestone(f, "IN_PROGRESS");
        assertThat(submit(f, version(f)).getStatus()).isEqualTo(409);
        tx.executeWithoutResult(s -> jdbc.update("update cf_milestone set status='COMPLETED' where id=?", milestone));
        var reviewed = submit(f, version(f));
        assertThat(reviewed.getStatus()).isEqualTo(200);
        assertThat(body(reviewed).path("status").asText()).isEqualTo("REVIEW");
        assertThat(body(reviewed).path("submissionNumber").asInt()).isEqualTo(1);
        assertThat(body(reviewed).path("lastSubmittedAt").isMissingNode()).isFalse();
        assertThat(count("cf_submission_member_snapshot", f.id())).isEqualTo(2);
        var members1 = mvc.perform(get("/api/projects/{id}/submission-members", f.id())
            .header("Authorization", f.leader().bearer())).andReturn().getResponse();
        assertThat(members1.getStatus()).isEqualTo(200);
        assertThat(body(members1).size()).isEqualTo(2);
        assertThat(body(members1).get(0).path("user").path("id").asLong()).isEqualTo(f.leader().id());
        assertThat(body(members1).get(0).path("wasLeader").asBoolean()).isTrue();
        assertThat(body(members1).get(1).path("user").path("id").asLong()).isEqualTo(f.member().id());

        var returned = mvc.perform(post("/api/projects/{id}/final-review/return", f.id())
            .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", body(reviewed).path("version").asLong(),
                "reason", "Improve documentation")))).andReturn().getResponse();
        assertThat(returned.getStatus()).isEqualTo(200);
        assertThat(body(returned).path("status").asText()).isEqualTo("IN_PROGRESS");
        memberships.addMember(f.leader().actor(), f.id(), f.outsider().id(), body(returned).path("version").asLong());
        var reviewedAgain = submit(f, version(f));
        assertThat(reviewedAgain.getStatus()).isEqualTo(200);
        assertThat(body(reviewedAgain).path("submissionNumber").asInt()).isEqualTo(2);
        assertThat(count("cf_submission_member_snapshot", f.id())).isEqualTo(5);
        assertThat(jdbc.queryForList("select event_type from cf_project_history where project_id=? and event_type in " +
            "('FINAL_SUBMITTED','RETURNED') order by id", String.class, f.id()))
            .containsExactly("FINAL_SUBMITTED", "RETURNED", "FINAL_SUBMITTED");
        assertThat(jdbc.queryForObject("select count(*) from cf_evaluation where project_id=?", Integer.class, f.id())).isZero();
    }

    @Test
    void acceptCalculatesServerRubricAndCannotBeRepeated() throws Exception {
        Fixture f = startedProject(false);
        task(f, "DONE");
        var reviewed = submit(f, version(f));
        assertThat(reviewed.getStatus()).isEqualTo(200);
        long reviewVersion = body(reviewed).path("version").asLong();
        var accepted = accept(f, reviewVersion, rubric(reviewVersion));
        assertThat(accepted.getStatus()).isEqualTo(200);
        JsonNode evaluation = body(accepted);
        assertThat(evaluation.path("totalScore").asInt()).isEqualTo(89);
        assertThat(evaluation.path("mentor").path("id").asLong()).isEqualTo(f.mentor().id());
        assertThat(evaluation.path("feedback").asText()).isEqualTo("Detailed assessment");
        assertThat(body(mvc.perform(get("/api/projects/{id}", f.id()).header("Authorization", f.leader().bearer()))
            .andReturn().getResponse()).path("status").asText()).isEqualTo("COMPLETED");
        assertThat(accept(f, reviewVersion, rubric(reviewVersion)).getStatus()).isEqualTo(409);
        var reread = mvc.perform(get("/api/projects/{id}/evaluation", f.id())
            .header("Authorization", f.leader().bearer())).andReturn().getResponse();
        assertThat(reread.getStatus()).isEqualTo(200);
        assertThat(body(reread)).isEqualTo(evaluation);
        assertThat(count("cf_evaluation", f.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=? and event_type='COMPLETED'",
            Integer.class, f.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='EVALUATION_RECEIVED'",
            Integer.class, f.id())).isEqualTo(1);
        var event = jdbc.queryForMap("select object_id,event_key,payload_json from cf_outbox_event where project_id=? " +
            "and event_type='EVALUATION_RECEIVED'", f.id());
        assertThat(event.get("object_id")).isEqualTo(evaluation.path("id").asLong());
        assertThat(event.get("event_key").toString()).contains(Long.toString(evaluation.path("id").asLong()));
        assertThat(event.get("payload_json").toString()).doesNotContain("Detailed assessment", "89");
    }

    @Test
    void validationAndPrivacyRejectInvalidAcceptWithoutChangingReview() throws Exception {
        Fixture f = startedProject(false);
        task(f, "DONE");
        var reviewed = submit(f, version(f));
        assertThat(reviewed.getStatus()).isEqualTo(200);
        long v = body(reviewed).path("version").asLong();
        for (String invalid : new String[] {
            "{\"ideaScore\":13.5,\"implementationScore\":27,\"taskScore\":18,\"technicalScore\":17," +
                "\"presentationScore\":14,\"feedback\":\"Valid\",\"expectedVersion\":"+v+"}",
            "{\"ideaScore\":\"13\",\"implementationScore\":27,\"taskScore\":18," +
                "\"technicalScore\":17,\"presentationScore\":14,\"feedback\":\"Valid\",\"expectedVersion\":"+v+"}",
            "{\"ideaScore\":13,\"implementationScore\":27,\"taskScore\":18," +
                "\"technicalScore\":17,\"presentationScore\":14,\"feedback\":\" \",\"expectedVersion\":"+v+"}",
            "{\"ideaScore\":13,\"implementationScore\":27,\"taskScore\":18," +
                "\"technicalScore\":17,\"presentationScore\":14,\"feedback\":\"Valid\"," +
                "\"expectedVersion\":"+v+",\"totalScore\":89}",
            "{\"ideaScore\":13,\"implementationScore\":27,\"taskScore\":18," +
                "\"technicalScore\":17,\"presentationScore\":14,\"feedback\":\"Valid\"," +
                "\"expectedVersion\":"+v+".5}"
        }) {
            assertThat(mvc.perform(post("/api/projects/{id}/final-review/accept", f.id())
                .header("Authorization", f.mentor().bearer()).contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
        }
        assertThat(accept(f, v, rubric(v), f.admin()).getStatus()).isEqualTo(403);
        assertThat(accept(f, v, rubric(v), f.outsider()).getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/projects/{id}/evaluation", f.id())
            .header("Authorization", f.outsider().bearer())).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(count("cf_evaluation", f.id())).isZero();
        assertThat(body(mvc.perform(get("/api/projects/{id}", f.id())
            .header("Authorization", f.leader().bearer())).andReturn().getResponse()).path("status").asText())
            .isEqualTo("REVIEW");
    }

    @Test
    void submissionDeduplicatesImplicitLeaderAndDoesNotCreateAnEvaluation() throws Exception {
        Fixture f = startedProject(false);
        memberships.addMember(f.leader().actor(), f.id(), f.leader().id(), version(f));
        task(f, "DONE");
        var reviewed = submit(f, version(f));
        assertThat(reviewed.getStatus()).isEqualTo(200);
        assertThat(count("cf_submission_member_snapshot", f.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select source from cf_submission_member_snapshot where project_id=?",
            String.class, f.id())).isEqualTo("LEADER");
        assertThat(count("cf_evaluation", f.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='EVALUATION_RECEIVED'",
            Integer.class, f.id())).isZero();
    }

    @Test
    void rollbackRestoresReviewEvaluationHistoryAndOutboxTogether() throws Exception {
        Fixture f = startedProject(false);
        task(f, "DONE");
        var reviewed = submit(f, version(f));
        assertThat(reviewed.getStatus()).isEqualTo(200);
        long v = body(reviewed).path("version").asLong();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            try { assertThat(accept(f, v, rubric(v)).getStatus()).isEqualTo(200); }
            catch (Exception e) { throw new RuntimeException(e); }
            throw new IllegalStateException("abort after evaluation and outbox");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, f.id())).isEqualTo("REVIEW");
        assertThat(count("cf_evaluation", f.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=? and event_type='COMPLETED'",
            Integer.class, f.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='EVALUATION_RECEIVED'",
            Integer.class, f.id())).isZero();
        assertThat(accept(f, v, rubric(v)).getStatus()).isEqualTo(200);
    }

    @Test
    void zeroAndMaximumScoresUseServerTotalAndImmutableEvaluation() throws Exception {
        for (int[] scores : new int[][] {{0,0,0,0,0,0}, {15,30,20,20,15,100}}) {
            Fixture f = startedProject(false);
            task(f, "DONE");
            var reviewed = submit(f, version(f));
            assertThat(reviewed.getStatus()).isEqualTo(200);
            long v = body(reviewed).path("version").asLong();
            var request = Map.<String,Object>of("ideaScore", scores[0], "implementationScore", scores[1],
                "taskScore", scores[2], "technicalScore", scores[3], "presentationScore", scores[4],
                "feedback", "Rubric edge", "expectedVersion", v);
            var accepted = accept(f, v, request);
            assertThat(accepted.getStatus()).isEqualTo(200);
            assertThat(body(accepted).path("totalScore").asInt()).isEqualTo(scores[5]);
            assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.update(
                "update cf_evaluation set total_score=total_score where project_id=?", f.id()))).isInstanceOf(Exception.class);
            assertThat(jdbc.queryForObject("select total_score from cf_evaluation where project_id=?", Integer.class, f.id()))
                .isEqualTo(scores[5]);
        }
    }

    org.springframework.mock.web.MockHttpServletResponse submit(Fixture f, long v) throws Exception {
        return mvc.perform(post("/api/projects/{id}/final-review/submit", f.id())
            .header("Authorization", f.leader().bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("expectedVersion", v)))).andReturn().getResponse();
    }
    org.springframework.mock.web.MockHttpServletResponse accept(Fixture f, long v, Map<String,Object> request) throws Exception {
        return accept(f, v, request, f.mentor());
    }
    org.springframework.mock.web.MockHttpServletResponse accept(Fixture f, long v, Map<String,Object> request, Session actor) throws Exception {
        var payload = new HashMap<>(request); payload.put("expectedVersion", v);
        return mvc.perform(post("/api/projects/{id}/final-review/accept", f.id())
            .header("Authorization", actor.bearer()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(payload))).andReturn().getResponse();
    }
}
