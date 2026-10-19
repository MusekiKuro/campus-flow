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
class AssistantContextIT {
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ProjectService projects;
    @Autowired AssistantContextService contexts;
    @Autowired ObjectMapper mapper;

    @Test
    void readsOnlyAccessibleProjectAndMarksBoundedListsAndDescriptionAsLimited() throws Exception {
        long leaderId = user();
        long outsideId = user();
        long teamId = team(leaderId);
        long categoryId = category();
        UUID session = UUID.randomUUID();
        Actor leader = new Actor(leaderId, GlobalRole.STUDENT, session);
        tx.executeWithoutResult(status -> jdbc.update("insert into cf_session_record(session_id,user_id,expires_at) values (?,?,now()+interval '1 hour')", session, leaderId));
        String projectTitle = "Assistant context " + UUID.randomUUID();
        projects.create(leader, new ProjectDraft(projectTitle, "d".repeat(2500), teamId, categoryId,
            LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 1)));
        long projectId = jdbc.queryForObject("select id from cf_project where title=?", Long.class, projectTitle);
        tx.executeWithoutResult(status -> {
            for (int i = 0; i < 51; i++) jdbc.update("insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
                "values (?,?,?,?,'TODO','MEDIUM','2026-11-01')", projectId, "Task " + i, i == 0 ? "x".repeat(500) : "Task", leaderId);
            for (int i = 0; i < 31; i++) jdbc.update("insert into cf_milestone(project_id,title,description,deadline,status) " +
                "values (?,?,'Milestone','2026-11-01','NOT_STARTED')", projectId, "Milestone " + i);
        });
        AssistantSnapshot snapshot = contexts.snapshot(leader, projectId, new AssistantChatRequest("Question", AssistantLocale.en, null));
        var root = mapper.readTree(snapshot.context());
        assertThat(snapshot.contextLimited()).isTrue();
        assertThat(root.path("taskCounts").path("total").asLong()).isEqualTo(51);
        assertThat(root.path("tasks").size()).isEqualTo(50);
        assertThat(root.path("milestones").size()).isEqualTo(30);
        assertThat(root.path("project").path("description").asString()).hasSize(2000);
        assertThat(root.path("project").path("sourceId").asString()).isEqualTo("project:" + projectId);
        assertThat(root.path("tasks").get(0).path("sourceId").asString()).startsWith("task:");
        assertThat(root.path("tasks").get(0).path("description").asString()).hasSize(400);
        assertThat(root.path("milestones").get(0).path("sourceId").asString()).startsWith("milestone:");

        UUID outsiderSession = UUID.randomUUID();
        tx.executeWithoutResult(status -> jdbc.update("insert into cf_session_record(session_id,user_id,expires_at) values (?,?,now()+interval '1 hour')", outsiderSession, outsideId));
        assertThatThrownBy(() -> contexts.snapshot(new Actor(outsideId, GlobalRole.STUDENT, outsiderSession), projectId,
            new AssistantChatRequest("Question", AssistantLocale.en, null))).isInstanceOf(ApiException.class)
            .satisfies(error -> assertThat(((ApiException) error).status().value()).isEqualTo(404));

        tx.executeWithoutResult(status -> jdbc.update("update cf_session_record set revoked_at=now() where session_id=?", session));
        assertThatThrownBy(() -> contexts.recheck(leader, projectId)).isInstanceOf(ApiException.class)
            .satisfies(error -> assertThat(((ApiException) error).status().value()).isEqualTo(401));
    }

    private long user() {
        return tx.execute(status -> {
            long id = jdbc.queryForObject("insert into jhi_user(id,login,password_hash,first_name,last_name,activated,lang_key,created_by,created_date) " +
                "values(nextval('sequence_generator'),?,'x','Assistant','Test',true,'en','system',now()) returning id",
                Long.class, "ai-" + UUID.randomUUID());
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_USER')", id);
            return id;
        });
    }

    private long team(long leaderId) {
        return tx.execute(status -> {
            long id = jdbc.queryForObject("insert into cf_team(name,description,created_by_user_id,updated_by_user_id) values (?,'Team',?,?) returning id",
                Long.class, "Assistant team " + UUID.randomUUID(), leaderId, leaderId);
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", id, leaderId);
            return id;
        });
    }

    private long category() {
        return tx.execute(status -> jdbc.queryForObject("insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id",
            Long.class, UUID.randomUUID().toString(), UUID.randomUUID().toString(), UUID.randomUUID().toString()));
    }
}
