package com.campusflow.project;

import static org.assertj.core.api.Assertions.*;

import com.campusflow.IntegrationTest;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.shared.ApiException;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class ProjectQueryIT {
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ProjectService projects;
    @Autowired ProjectMembershipService members;
    @Autowired ProjectQueryService query;
    @Autowired InitialReviewService review;

    @Test
    void projectListScopesBeforeCountAndAppliesCombinedFiltersAndProgress() {
        long leader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long selected = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long otherLeader = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_USER"));
        long mentor = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_MENTOR"));
        long admin = tx.execute(s -> ProjectTestSupport.user(jdbc, "ROLE_ADMIN"));
        long team = tx.execute(s -> ProjectTestSupport.team(jdbc, leader));
        long otherTeam = tx.execute(s -> ProjectTestSupport.team(jdbc, otherLeader));
        tx.executeWithoutResult(s -> ProjectTestSupport.teamMember(jdbc, team, selected));
        long category = tx.execute(s -> ProjectTestSupport.category(jdbc));
        var l = ProjectTestSupport.actor(leader, GlobalRole.STUDENT);
        var s = ProjectTestSupport.actor(selected, GlobalRole.STUDENT);
        var o = ProjectTestSupport.actor(otherLeader, GlobalRole.STUDENT);
        var m = ProjectTestSupport.actor(mentor, GlobalRole.MENTOR);
        var a = ProjectTestSupport.actor(admin, GlobalRole.ADMIN);
        var first = projects.create(l, draft("Alpha Work", team, category));
        var second = projects.create(l, draft("Beta Work", team, category));
        var hidden = projects.create(o, draft("Hidden Work", otherTeam, category));
        members.addMember(l, first.id(), selected, first.version());
        second = review.assignMentor(a, second.id(), new MentorAssignmentRequest(mentor, second.version()));
        second = review.transition(l, second.id(), InitialAction.SUBMIT, second.version(), null);
        tx.executeWithoutResult(t -> {
            jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
                "values (?,'One','Task',?,'DONE','MEDIUM','2026-10-20')", first.id(), leader);
            jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
                "values (?,'Two','Task',?,'TODO','MEDIUM','2026-10-20')", first.id(), leader);
        });
        assertThat(page(s, 0, 20, "id,asc", null, null, null, null, null, null).totalElements()).isEqualTo(1);
        assertThat(page(s, 0, 20, "id,asc", null, null, null, null, null, null).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(first.id());
        assertThat(page(s, 0, 20, "id,asc", null, null, null, null, null, null).content().getFirst().progressPercent())
            .isEqualTo(50);
        assertThat(page(l, 0, 1, "title,desc", null, null, null, null, null, null).totalElements()).isEqualTo(2);
        assertThat(page(l, 1, 1, "title,desc", null, null, null, null, null, null).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(first.id());
        assertThat(page(m, 0, 20, "id,asc", null, null, null, null, null, null).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(second.id());
        assertThat(page(a, 0, 20, "id,asc", null, ProjectStatus.SUBMITTED, category, mentor, true, team).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(second.id());
        assertThat(page(a, 0, 20, "id,asc", null, null, null, mentor, false, null).content()).isEmpty();
        assertThat(page(a, 0, 20, "id,asc", "Alpha", null, null, null, null, null).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(first.id());
        assertThat(page(a, 0, 20, "id,asc", "Project Tester", null, null, null, null, null).totalElements())
            .isGreaterThanOrEqualTo(2);
        assertThat(page(l, 10, 1, "deadline,asc", null, null, null, null, null, null).content()).isEmpty();
        assertThatThrownBy(() -> page(l, 0, 101, "id,asc", null, null, null, null, null, null))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(400));
        assertThatThrownBy(() -> page(l, 0, 20, "status,asc", null, null, null, null, null, null))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(400));
        assertThat(hidden.id()).isNotEqualTo(first.id());

        assertThat(page(l, 0, 20, "id,asc", null, null, null, null, null, null).content().get(1).progressPercent())
            .isZero();
        tx.executeWithoutResult(t -> {
            jdbc.update("update cf_task set status='DONE' where project_id=? and status='TODO'", first.id());
            jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline,deleted_at,deleted_by_user_id) " +
                "values (?,'Excluded','Task',?,'TODO','MEDIUM','2026-10-20',now(),?)", first.id(), leader, leader);
            jdbc.update("update jhi_user set first_name='UniqueMentor' where id=?", mentor);
            jdbc.update("update jhi_user set first_name='UniqueMember' where id=?", selected);
        });
        assertThat(page(l, 0, 20, "id,asc", "Alpha Work", null, null, null, null, null).content().getFirst().progressPercent())
            .isEqualTo(100);
        assertThat(page(a, 0, 20, "id,asc", "UniqueMentor", null, null, null, null, null).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(second.id());
        assertThat(page(a, 0, 20, "id,asc", "UniqueMember", null, null, null, null, null).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(first.id());
        var duplicateTitle = projects.create(l, draft("Alpha Work", team, category));
        var wildcardTitle = projects.create(l, draft("Rate_100%", team, category));
        assertThat(page(l, 0, 20, "title,asc", "Alpha Work", null, null, null, null, null).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(first.id(), duplicateTitle.id());
        assertThat(page(l, 0, 20, "id,asc", "_", null, null, null, null, null).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(wildcardTitle.id());
        assertThat(page(l, 0, 20, "id,asc", "%", null, null, null, null, null).content())
            .extracting(ProjectSummaryDTO::id).containsExactly(wildcardTitle.id());
        assertThatThrownBy(() -> page(l, -1, 20, "id,asc", null, null, null, null, null, null))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status().value()).isEqualTo(400));
    }

    private PageProjectSummaryDTO page(com.campusflow.access.Actor actor, int page, int size, String sort, String search,
                                       ProjectStatus status, Long category, Long mentor, Boolean assigned, Long team) {
        return query.search(actor, page, size, sort, search, status, category, mentor, assigned, team);
    }
    private static ProjectDraft draft(String title, long team, long category) {
        return new ProjectDraft(title, "Description", team, category, LocalDate.of(2026,10,1), LocalDate.of(2026,11,1));
    }
}
