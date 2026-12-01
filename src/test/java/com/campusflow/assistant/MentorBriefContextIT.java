package com.campusflow.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusflow.IntegrationTest;
import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.project.ProjectDraft;
import com.campusflow.project.ProjectService;
import com.campusflow.shared.ApiException;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
class MentorBriefContextIT {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    ProjectService projects;

    @Autowired
    MentorBriefContextService contexts;

    @Autowired
    ObjectMapper mapper;

    @Test
    void onlyAssignedMentorAndAdminReadTheReviewerSnapshotAndNamesAreAnonymised() throws Exception {
        long leaderId = user("ROLE_USER", "Secretname");
        long mentorId = user("ROLE_MENTOR", "Mentor");
        long otherMentorId = user("ROLE_MENTOR", "Other");
        long adminId = user("ROLE_ADMIN", "Admin");
        long teamId = team(leaderId);
        long categoryId = category();
        Actor leader = actor(leaderId, GlobalRole.STUDENT);
        Actor mentor = actor(mentorId, GlobalRole.MENTOR);
        Actor otherMentor = actor(otherMentorId, GlobalRole.MENTOR);
        Actor admin = actor(adminId, GlobalRole.ADMIN);
        String title = "Brief context " + UUID.randomUUID();
        projects.create(leader, new ProjectDraft(title, "Desc", teamId, categoryId, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 20)));
        long projectId = jdbc.queryForObject("select id from cf_project where title=?", Long.class, title);
        tx.executeWithoutResult(status -> {
            jdbc.update("update cf_project set mentor_id=? where id=?", mentorId, projectId);
            jdbc.update(
                "insert into cf_milestone(project_id,title,description,deadline,status) values (?,'M1','Open milestone','2026-11-01','NOT_STARTED')",
                projectId
            );
            jdbc.update(
                "insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) values (?,'T1','Task',?,'DONE','MEDIUM','2026-11-01')",
                projectId,
                leaderId
            );
            jdbc.update(
                "insert into cf_mentor_feedback(project_id,mentor_id,text,created_by_user_id,updated_by_user_id,created_at,updated_at) values (?,?,'Please add tests',?,?,now(),now())",
                projectId,
                mentorId,
                mentorId,
                mentorId
            );
        });

        AssistantSnapshot snapshot = contexts.snapshot(mentor, projectId);
        var root = mapper.readTree(snapshot.context());
        assertThat(root.path("milestones").get(0).path("checked").asBoolean()).isFalse();
        assertThat(root.path("teamContribution").path("participants").get(0).path("participant").asString()).isEqualTo("P1");
        assertThat(root.path("teamContribution").path("totalDoneTasks").asInt()).isEqualTo(1);
        assertThat(root.path("mentorFeedback").get(0).path("text").asString()).isEqualTo("Please add tests");
        assertThat(snapshot.context()).doesNotContain("Secretname");
        assertThat(snapshot.sources()).containsKey("project:" + projectId);
        assertThat(contexts.snapshot(admin, projectId).projectId()).isEqualTo(projectId);

        assertThatThrownBy(() -> contexts.snapshot(otherMentor, projectId))
            .isInstanceOf(ApiException.class)
            .satisfies(error -> assertThat(((ApiException) error).status().value()).isEqualTo(404));
        assertThatThrownBy(() -> contexts.snapshot(leader, projectId))
            .isInstanceOf(ApiException.class)
            .satisfies(error -> assertThat(((ApiException) error).status().value()).isEqualTo(403));

        tx.executeWithoutResult(status -> jdbc.update("update cf_project set mentor_id=? where id=?", otherMentorId, projectId));
        assertThatThrownBy(() -> contexts.recheck(mentor, projectId))
            .isInstanceOf(ApiException.class)
            .satisfies(error -> assertThat(((ApiException) error).status().value()).isEqualTo(404));
    }

    private Actor actor(long userId, GlobalRole role) {
        UUID session = UUID.randomUUID();
        tx.executeWithoutResult(status ->
            jdbc.update(
                "insert into cf_session_record(session_id,user_id,expires_at) values (?,?,now()+interval '1 hour')",
                session,
                userId
            )
        );
        return new Actor(userId, role, session);
    }

    private long user(String authority, String firstName) {
        return tx.execute(status -> {
            long id = jdbc.queryForObject(
                "insert into jhi_user(id,login,password_hash,first_name,last_name,activated,lang_key,created_by,created_date) " +
                    "values(nextval('sequence_generator'),?,'x',?,'Test',true,'en','system',now()) returning id",
                Long.class,
                "bf-" + UUID.randomUUID(),
                firstName
            );
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", id, authority);
            return id;
        });
    }

    private long team(long leaderId) {
        return tx.execute(status -> {
            long id = jdbc.queryForObject(
                "insert into cf_team(name,description,created_by_user_id,updated_by_user_id) values (?,'Team',?,?) returning id",
                Long.class,
                "Brief team " + UUID.randomUUID(),
                leaderId,
                leaderId
            );
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", id, leaderId);
            return id;
        });
    }

    private long category() {
        return tx.execute(status ->
            jdbc.queryForObject(
                "insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id",
                Long.class,
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString()
            )
        );
    }
}
