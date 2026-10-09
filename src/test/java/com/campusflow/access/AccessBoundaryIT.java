package com.campusflow.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusflow.CampusFlowJdbcFixture;
import com.campusflow.IntegrationTest;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.ProjectRepository;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.VersionedRequest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
class AccessBoundaryIT {

    @Autowired
    private CampusFlowJdbcFixture fixture;

    @Autowired
    private ProjectAccessPolicy access;

    @Autowired
    private ContentAccessPolicy content;

    @Autowired
    private ProjectRepository projects;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private GlobalRoleResolver roles;

    @Autowired
    private ObjectMapper json;

    private static Actor student(long id) {
        return new Actor(id, GlobalRole.STUDENT, UUID.randomUUID());
    }

    @Test
    void teamMemberWithoutProjectMemberCannotRead() {
        var graph = fixture.projectGraph();
        Actor member = student(graph.memberId());
        assertThatThrownBy(() -> access.requireRead(member, graph.projectId())).isInstanceOfSatisfying(ApiException.class, error ->
            assertThat(error.status().value()).isEqualTo(404)
        );
        assertThat(projects.findAll(access.visibleProjects(member))).isEmpty();
        assertThat(access.countVisible(member)).isZero();
    }

    @Test
    void leaderIsImplicitParticipant() {
        var graph = fixture.projectGraph();
        Actor leader = student(graph.leaderId());
        assertThat(access.requireRead(leader, graph.projectId()).getId()).isEqualTo(graph.projectId());
        assertThat(access.effectiveParticipantIds(graph.projectId())).contains(graph.leaderId()).doesNotContain(graph.memberId());
    }

    @Test
    void revokedMembershipHidesEveryProjection() {
        var graph = fixture.projectGraph();
        Actor member = student(graph.memberId());
        transactions.executeWithoutResult(status ->
            jdbc.update(
                "insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                graph.projectId(),
                graph.memberId()
            )
        );
        assertThat(access.requireRead(member, graph.projectId()).getId()).isEqualTo(graph.projectId());
        assertThat(projects.count(access.visibleProjects(member))).isEqualTo(1);
        assertThat(access.effectiveParticipantIds(graph.projectId())).contains(graph.memberId());

        transactions.executeWithoutResult(status ->
            jdbc.update(
                "update cf_project_member set left_at=now(),left_by_user_id=? where project_id=? and user_id=? and left_at is null",
                graph.leaderId(),
                graph.projectId(),
                graph.memberId()
            )
        );
        assertThatThrownBy(() -> access.requireRead(member, graph.projectId())).isInstanceOfSatisfying(ApiException.class, error ->
            assertThat(error.status().value()).isEqualTo(404)
        );
        assertThat(projects.findAll(access.visibleProjects(member))).isEmpty();
        assertThat(access.countVisible(member)).isZero();
        assertThat(access.effectiveParticipantIds(graph.projectId())).doesNotContain(graph.memberId());
    }

    @Test
    void currentGlobalRoleWinsOverLegacyUserAuthority() {
        long admin = transactions.execute(status -> {
            long id = fixture.user("ROLE_USER");
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_ADMIN')", id);
            return id;
        });
        assertThat(roles.requireCurrent(new Actor(admin, GlobalRole.ADMIN, UUID.randomUUID())).getId()).isEqualTo(admin);
        assertThatThrownBy(() -> roles.requireCurrent(student(admin))).isInstanceOf(ApiException.class);
    }

    @Test
    void unknownWriteFieldsCannotEscalatePrivileges() {
        assertThat(json.isEnabled(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)).isTrue();
        assertThatThrownBy(() -> json.readValue("{\"expectedVersion\":1,\"role\":\"ADMIN\"}", VersionedRequest.class)).hasMessageContaining(
            "role"
        );
    }

    @Test
    void taskContentTargetCannotCrossProjects() {
        var first = fixture.projectGraph();
        var second = fixture.projectGraph();
        long taskId = transactions.execute(status ->
            jdbc.queryForObject(
                "insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
                    "values (?,?,?,?,'TODO','MEDIUM',current_date + 1) returning id",
                Long.class,
                first.projectId(),
                "Task",
                "Description",
                first.leaderId()
            )
        );
        assertThatThrownBy(() ->
            content.require(student(second.leaderId()), new ContentTarget(second.projectId(), taskId), ContentAction.READ)
        ).isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status().value()).isEqualTo(404));
    }

    @Test
    void reviewAllowsDiscussionAndMentorFeedbackButNoFileMutations() {
        var graph = fixture.projectGraph();
        long mentorId = transactions.execute(status -> {
            long id = fixture.user("ROLE_MENTOR");
            jdbc.update("update cf_project set mentor_id=?,status='REVIEW' where id=?", id, graph.projectId());
            return id;
        });
        long adminId = transactions.execute(status -> fixture.user("ROLE_ADMIN"));
        var target = new ContentTarget(graph.projectId(), null);
        Actor mentor = new Actor(mentorId, GlobalRole.MENTOR, UUID.randomUUID());
        Actor admin = new Actor(adminId, GlobalRole.ADMIN, UUID.randomUUID());
        assertThat(content.require(student(graph.leaderId()), target, ContentAction.CREATE_COMMENT).getId()).isEqualTo(graph.projectId());
        assertThat(content.require(mentor, target, ContentAction.CREATE_COMMENT).getId()).isEqualTo(graph.projectId());
        assertThat(content.require(mentor, target, ContentAction.CREATE_FEEDBACK).getId()).isEqualTo(graph.projectId());
        assertThatThrownBy(() -> content.require(mentor, target, ContentAction.UPLOAD_FILE)).isInstanceOfSatisfying(
            ApiException.class,
            error -> assertThat(error.status().value()).isEqualTo(403)
        );
        assertThatThrownBy(() -> content.require(admin, target, ContentAction.CREATE_COMMENT)).isInstanceOfSatisfying(
            ApiException.class,
            error -> assertThat(error.status().value()).isEqualTo(403)
        );
        assertThatThrownBy(() -> content.require(admin, target, ContentAction.MODERATE_COMMENT)).isInstanceOfSatisfying(
            ApiException.class,
            error -> assertThat(error.status().value()).isEqualTo(403)
        );
        assertThatThrownBy(() -> content.require(student(graph.leaderId()), target, ContentAction.CREATE_FEEDBACK)).isInstanceOfSatisfying(
            ApiException.class,
            error -> assertThat(error.status().value()).isEqualTo(403)
        );
    }

    @Test
    void completedProjectContentIsReadOnly() {
        var graph = fixture.projectGraph();
        transactions.executeWithoutResult(status -> jdbc.update("update cf_project set status='COMPLETED' where id=?", graph.projectId()));
        var actor = student(graph.leaderId());
        var target = new ContentTarget(graph.projectId(), null);
        assertThat(content.require(actor, target, ContentAction.READ).getId()).isEqualTo(graph.projectId());
        assertThatThrownBy(() -> content.require(actor, target, ContentAction.CREATE_COMMENT)).isInstanceOfSatisfying(
            ApiException.class,
            error -> assertThat(error.status().value()).isEqualTo(403)
        );
        assertThatThrownBy(() -> content.require(actor, target, ContentAction.UPLOAD_FILE)).isInstanceOfSatisfying(
            ApiException.class,
            error -> assertThat(error.status().value()).isEqualTo(403)
        );
    }
}
