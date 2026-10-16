package com.campusflow.project;

import static org.assertj.core.api.Assertions.*;

import com.campusflow.IntegrationTest;
import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class InitialReviewIT {
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ProjectService projects;
    @Autowired InitialReviewService review;
    @Autowired ProjectQueryService query;

    @Test
    void unassignedSubmissionWaitsForAdmin() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        long mentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        Actor l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        var created = projects.create(l, new ProjectDraft("Idea", "Description", team, category,
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 20)));
        var submitted = review.transition(l, created.id(), InitialAction.SUBMIT, created.version(), null);
        assertThat(submitted.status()).isEqualTo(ProjectStatus.SUBMITTED);
        assertThat(submitted.mentorId()).isNull();
        assertThat(submitted.submissionNumber()).isZero();
        assertThat(submitted.lastSubmittedAt()).isNull();
        assertThat(query.search(ProjectTestSupport.actor(admin, GlobalRole.ADMIN), 0, 20, "id,asc", null,
            ProjectStatus.SUBMITTED, null, null, false, null).content()).extracting(ProjectSummaryDTO::id)
            .contains(created.id());
        assertThatThrownBy(() -> review.transition(ProjectTestSupport.actor(mentor, GlobalRole.MENTOR), created.id(),
            InitialAction.APPROVE, submitted.version(), null)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.status().value()).isEqualTo(404));
    }

    @Test
    void blockedOrDemotedMentorCannotBeAssigned() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long mentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        var a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);
        var p = projects.create(l, new ProjectDraft("Idea", "Description", team, category,
            LocalDate.of(2026,10,1), LocalDate.of(2026,11,1)));
        tx.executeWithoutResult(s -> jdbc.update("update jhi_user set activated=false where id=?", mentor));
        assertThatThrownBy(() -> review.assignMentor(a, p.id(), new MentorAssignmentRequest(mentor, p.version())))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        tx.executeWithoutResult(s -> {
            jdbc.update("update jhi_user set activated=true where id=?", mentor);
            jdbc.update("delete from jhi_user_authority where user_id=? and authority_name='ROLE_MENTOR'", mentor);
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_USER')", mentor);
        });
        assertThatThrownBy(() -> review.assignMentor(a, p.id(), new MentorAssignmentRequest(mentor, p.version())))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThat(projects.get(l, p.id()).mentorId()).isNull();
        assertThat(projects.history(l, p.id())).hasSize(1);
    }

    @Test
    void onlyAssignedMentorDecidesAndReassignmentRevokesOldAccess() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long firstMentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long nextMentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        Actor l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        Actor first = ProjectTestSupport.actor(firstMentor, GlobalRole.MENTOR);
        Actor next = ProjectTestSupport.actor(nextMentor, GlobalRole.MENTOR);
        Actor a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);
        var p = projects.create(l, new ProjectDraft("Idea", "Description", team, category,
            LocalDate.of(2026,10,1), LocalDate.of(2026,11,1)));
        p = review.assignMentor(a, p.id(), new MentorAssignmentRequest(firstMentor, p.version()));
        p = review.transition(l, p.id(), InitialAction.SUBMIT, p.version(), null);
        assertThat(projects.get(first, p.id()).id()).isEqualTo(p.id());
        var changed = review.assignMentor(a, p.id(), new MentorAssignmentRequest(nextMentor, p.version()));
        assertThat(review.assignMentor(a, p.id(), new MentorAssignmentRequest(nextMentor, changed.version())).version())
            .isEqualTo(changed.version());
        assertThatThrownBy(() -> projects.get(first, changed.id())).isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.status().value()).isEqualTo(404));
        assertThatThrownBy(() -> review.transition(first, changed.id(), InitialAction.APPROVE, changed.version(), null))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(404));
        assertThat(review.transition(next, changed.id(), InitialAction.APPROVE, changed.version(), null).status())
            .isEqualTo(ProjectStatus.APPROVED);
        assertThat(jdbc.queryForObject("select count(*) from cf_project_history where project_id=? and event_type='MENTOR_ASSIGNED'",
            Integer.class, changed.id())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=? and event_type='MENTOR_ASSIGNED'",
            Integer.class, changed.id())).isEqualTo(3);
        var assignments = jdbc.queryForList("select event_key,object_id,payload_json->>'subjectUserId' subject," +
            "payload_json->>'detailCode' detail from cf_outbox_event where project_id=? and event_type='MENTOR_ASSIGNED' order by id",
            changed.id());
        long latestHistory = jdbc.queryForObject("select max(id) from cf_project_history where project_id=? and event_type='MENTOR_ASSIGNED'",
            Long.class, changed.id());
        assertThat(assignments).hasSize(3);
        assertThat(assignments.get(1).get("object_id")).isEqualTo(latestHistory);
        assertThat(assignments.get(2).get("object_id")).isEqualTo(latestHistory);
        assertThat(assignments.get(1).get("subject")).isEqualTo(Long.toString(firstMentor));
        assertThat(assignments.get(1).get("detail")).isEqualTo("mentor.assignmentEnded");
        assertThat(assignments.get(2).get("subject")).isEqualTo(Long.toString(nextMentor));
        assertThat(assignments.get(2).get("detail")).isEqualTo("mentor.assigned");
        assertThat(assignments.get(1).get("event_key")).isNotEqualTo(assignments.get(2).get("event_key"));
    }

    @Test
    void rejectWithdrawAndResubmitPreserveHistory() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long mentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        Actor l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        Actor m = ProjectTestSupport.actor(mentor, GlobalRole.MENTOR);
        Actor a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);
        var p = projects.create(l, new ProjectDraft("Idea", "Description", team, category,
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)));
        p = review.assignMentor(a, p.id(), new MentorAssignmentRequest(mentor, p.version()));
        p = review.transition(l, p.id(), InitialAction.SUBMIT, p.version(), null);
        p = review.transition(l, p.id(), InitialAction.WITHDRAW, p.version(), null);
        p = review.transition(l, p.id(), InitialAction.SUBMIT, p.version(), null);
        p = review.transition(m, p.id(), InitialAction.REJECT, p.version(), "Revise details");
        p = review.transition(l, p.id(), InitialAction.REVISE, p.version(), null);
        p = review.transition(l, p.id(), InitialAction.SUBMIT, p.version(), null);
        p = review.transition(m, p.id(), InitialAction.APPROVE, p.version(), null);
        p = review.transition(l, p.id(), InitialAction.START, p.version(), null);
        assertThat(p.status()).isEqualTo(ProjectStatus.IN_PROGRESS);
        assertThat(p.submissionNumber()).isZero();
        assertThat(projects.history(l, p.id())).extracting(h -> h.eventType().name()).containsExactly(
            "CREATED", "MENTOR_ASSIGNED", "SUBMITTED", "WITHDRAWN", "SUBMITTED", "REJECTED", "REVISED",
            "SUBMITTED", "APPROVED", "STARTED");
        assertThat(projects.history(l, p.id()).stream().filter(h -> h.eventType().name().equals("REJECTED"))
            .findFirst().orElseThrow().reason()).isEqualTo("Revise details");
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=?", Integer.class, p.id()))
            .isEqualTo(3);
        long rejectedHistory = jdbc.queryForObject("select id from cf_project_history where project_id=? and event_type='REJECTED'",
            Long.class, p.id());
        assertThat(jdbc.queryForObject("select object_id from cf_outbox_event where project_id=? and event_type='PROJECT_REJECTED'",
            Long.class, p.id())).isEqualTo(rejectedHistory);
    }

    @Test
    void mentorAssignmentRollsBackProjectHistoryAndOutboxTogether() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long mentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        Actor l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        Actor a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);
        var p = projects.create(l, new ProjectDraft("Rollback", "Description", team, category,
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            review.assignMentor(a, p.id(), new MentorAssignmentRequest(mentor, p.version()));
            throw new IllegalStateException("abort after outbox write");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(projects.get(l, p.id()).mentorId()).isNull();
        assertThat(projects.get(l, p.id()).version()).isEqualTo(p.version());
        assertThat(projects.history(l, p.id())).extracting(h -> h.eventType().name()).containsExactly("CREATED");
        assertThat(jdbc.queryForObject("select count(*) from cf_outbox_event where project_id=?", Integer.class, p.id()))
            .isZero();
    }
}
