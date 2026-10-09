package com.campusflow.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusflow.CampusFlowJdbcFixture;
import com.campusflow.IntegrationTest;
import javax.sql.DataSource;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class SchemaIT {

    @Autowired
    private CampusFlowJdbcFixture fixture;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private SpringLiquibase liquibase;

    @Test
    void migratesOnPostgresql() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
        }
        assertThat(jdbc.queryForObject("select to_regclass('public.cf_project')", String.class)).isEqualTo("cf_project");
        assertThat(
            jdbc.queryForObject(
                "select count(*) from pg_indexes where tablename='cf_project_member' and indexname='ux_cf_project_member_active_pair'",
                Integer.class
            )
        ).isEqualTo(1);
    }

    @Test
    void rejectsDuplicateActiveMembershipAndSecondEvaluation() {
        var graph = fixture.projectGraph();
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update(
                    "insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?, 'MEMBER',now())",
                    graph.teamId(),
                    graph.memberId()
                )
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        transactions.executeWithoutResult(status ->
            jdbc.update(
                "insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                graph.projectId(),
                graph.memberId()
            )
        );
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update(
                    "insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                    graph.projectId(),
                    graph.memberId()
                )
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        transactions.executeWithoutResult(status ->
            jdbc.update(
                "insert into cf_evaluation(project_id,mentor_id,idea_score,implementation_score,task_score,technical_score,presentation_score,total_score,feedback) values (?,?,1,1,1,1,1,5,'Accepted')",
                graph.projectId(),
                graph.leaderId()
            )
        );
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update(
                    "insert into cf_evaluation(project_id,mentor_id,idea_score,implementation_score,task_score,technical_score,presentation_score,total_score,feedback) values (?,?,1,1,1,1,1,5,'Again')",
                    graph.projectId(),
                    graph.leaderId()
                )
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void activeProjectMemberRequiresActiveTeamMembershipAtCommit() {
        var graph = fixture.projectGraph();
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update(
                    "insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                    graph.projectId(),
                    graph.outsiderId()
                )
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void laterMembershipUpdateCannotStrandAnActiveProjectMember() {
        var graph = fixture.projectGraph();
        transactions.executeWithoutResult(status ->
            jdbc.update(
                "insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                graph.projectId(),
                graph.memberId()
            )
        );
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update(
                    "update cf_team_member set left_at=now(),left_by_user_id=? where team_id=? and user_id=? and left_at is null",
                    graph.leaderId(),
                    graph.teamId(),
                    graph.memberId()
                )
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        transactions.executeWithoutResult(status -> {
            jdbc.update(
                "update cf_project_member set left_at=now(),left_by_user_id=? where project_id=? and user_id=? and left_at is null",
                graph.leaderId(),
                graph.projectId(),
                graph.memberId()
            );
            jdbc.update(
                "update cf_team_member set left_at=now(),left_by_user_id=? where team_id=? and user_id=? and left_at is null",
                graph.leaderId(),
                graph.teamId(),
                graph.memberId()
            );
        });
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cf_project_member where project_id=? and user_id=? and left_at is null",
                Integer.class,
                graph.projectId(),
                graph.memberId()
            )
        ).isZero();
    }

    @Test
    void roleChangeIsConstrainedButEmergencyBlockingPreservesHistory() {
        var graph = fixture.projectGraph();
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_ADMIN')", graph.memberId())
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
        transactions.executeWithoutResult(status -> jdbc.update("update jhi_user set activated=false where id=?", graph.memberId()));
        assertThat(
            jdbc.queryForObject("select count(*) from cf_team_member where user_id=? and left_at is null", Integer.class, graph.memberId())
        ).isEqualTo(1);
    }

    @Test
    void teamClosureChecksLaterUpdatesAndKeepsImmutableRecords() {
        var graph = fixture.projectGraph();
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update("update cf_team set closed_at=now(),closed_by_user_id=? where id=?", graph.leaderId(), graph.teamId())
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        long historyId = transactions.execute(status -> {
            long id = jdbc.queryForObject(
                "insert into cf_project_history(project_id,event_type,actor_id,previous_status,new_status,occurred_at) " +
                    "values (?,'CREATED',?,null,'DRAFT',now()) returning id",
                Long.class,
                graph.projectId(),
                graph.leaderId()
            );
            jdbc.update(
                "insert into cf_submission_member_snapshot(project_id,submission_number,user_id,source,captured_at) " +
                    "values (?,1,?,'LEADER',now())",
                graph.projectId(),
                graph.leaderId()
            );
            return id;
        });
        transactions.executeWithoutResult(status -> {
            jdbc.update("update cf_project set status='COMPLETED' where id=?", graph.projectId());
            jdbc.update(
                "update cf_team_member set left_at=now(),left_by_user_id=? where team_id=? and left_at is null",
                graph.leaderId(),
                graph.teamId()
            );
            jdbc.update("update cf_team set closed_at=now(),closed_by_user_id=? where id=?", graph.leaderId(), graph.teamId());
        });
        assertThat(jdbc.queryForObject("select count(*) from cf_project_history where id=?", Integer.class, historyId)).isEqualTo(1);
        assertThat(
            jdbc.queryForObject("select count(*) from cf_submission_member_snapshot where project_id=?", Integer.class, graph.projectId())
        ).isEqualTo(1);
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status -> jdbc.update("update cf_project_history set reason='changed' where id=?", historyId))
        ).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update("delete from cf_submission_member_snapshot where project_id=?", graph.projectId())
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void closedTeamCannotAcquireNewUnfinishedProject() {
        var graph = fixture.projectGraph();
        long categoryId = jdbc.queryForObject("select category_id from cf_project where id=?", Long.class, graph.projectId());
        transactions.executeWithoutResult(status -> {
            jdbc.update("update cf_project set status='COMPLETED' where id=?", graph.projectId());
            jdbc.update(
                "update cf_team_member set left_at=now(),left_by_user_id=? where team_id=? and left_at is null",
                graph.leaderId(),
                graph.teamId()
            );
            jdbc.update("update cf_team set closed_at=now(),closed_by_user_id=? where id=?", graph.leaderId(), graph.teamId());
        });
        assertThat(jdbc.queryForObject("select status from cf_project where id=?", String.class, graph.projectId())).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("select closed_at is not null from cf_team where id=?", Boolean.class, graph.teamId())).isTrue();

        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update(
                    "insert into cf_project(team_id,category_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                        "values (?,?,?,?,'DRAFT',current_date,current_date + 30,0,false)",
                    graph.teamId(),
                    categoryId,
                    "Late draft " + java.util.UUID.randomUUID(),
                    "Description"
                )
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void childDeadlineAndAssigneeAreDatabaseInvariants() {
        var graph = fixture.projectGraph();
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update(
                    "insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
                        "values (?,?,?,?,'TODO','MEDIUM',current_date + 31)",
                    graph.projectId(),
                    "Task",
                    "Description",
                    graph.leaderId()
                )
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update(
                    "insert into cf_task(project_id,title,description,assignee_id,status,priority,deadline) " +
                        "values (?,?,?,?,'TODO','MEDIUM',current_date + 1)",
                    graph.projectId(),
                    "Task",
                    "Description",
                    graph.memberId()
                )
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void reapplyingMigrationLeavesExistingDataAndChangelogUntouched() throws Exception {
        var graph = fixture.projectGraph();
        int changesBefore = jdbc.queryForObject("select count(*) from databasechangelog where id like '202610080001%'", Integer.class);
        int usersBefore = jdbc.queryForObject("select count(*) from jhi_user", Integer.class);
        liquibase.afterPropertiesSet();
        assertThat(jdbc.queryForObject("select count(*) from databasechangelog where id like '202610080001%'", Integer.class)).isEqualTo(
            changesBefore
        );
        assertThat(jdbc.queryForObject("select count(*) from jhi_user", Integer.class)).isEqualTo(usersBefore);
        assertThat(jdbc.queryForObject("select count(*) from cf_project where id=?", Integer.class, graph.projectId())).isEqualTo(1);
    }

    @Test
    void deletedProjectCannotBeRestoredOrCompletedProjectDeleted() {
        var graph = fixture.projectGraph();
        transactions.executeWithoutResult(status ->
            jdbc.update("update cf_project set deleted_at=now(),deleted_by_user_id=? where id=?", graph.leaderId(), graph.projectId())
        );
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update("update cf_project set deleted_at=null,deleted_by_user_id=null where id=?", graph.projectId())
            )
        ).isInstanceOf(DataIntegrityViolationException.class);

        var completed = fixture.projectGraph();
        transactions.executeWithoutResult(status ->
            jdbc.update("update cf_project set status='COMPLETED' where id=?", completed.projectId())
        );
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update(
                    "update cf_project set deleted_at=now(),deleted_by_user_id=? where id=?",
                    completed.leaderId(),
                    completed.projectId()
                )
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void teamMemberIdentityCannotMoveLeaderToAnotherTeam() {
        var graph = fixture.projectGraph();
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status -> {
                long otherTeam = jdbc.queryForObject(
                    "insert into cf_team(name,description) values (?,?) returning id",
                    Long.class,
                    "Other team " + java.util.UUID.randomUUID(),
                    "Description"
                );
                jdbc.update(
                    "update cf_team_member set team_id=? where team_id=? and user_id=? and left_at is null",
                    otherTeam,
                    graph.teamId(),
                    graph.leaderId()
                );
            })
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void leadershipCanTransferAtomicallyWithoutALeaderlessCommit() {
        var graph = fixture.projectGraph();
        transactions.executeWithoutResult(status -> {
            jdbc.update(
                "update cf_team_member set role='MEMBER' where team_id=? and user_id=? and left_at is null",
                graph.teamId(),
                graph.leaderId()
            );
            jdbc.update(
                "update cf_team_member set role='LEADER' where team_id=? and user_id=? and left_at is null",
                graph.teamId(),
                graph.memberId()
            );
        });
        assertThat(
            jdbc.queryForObject(
                "select user_id from cf_team_member where team_id=? and role='LEADER' and left_at is null",
                Long.class,
                graph.teamId()
            )
        ).isEqualTo(graph.memberId());
    }

    @Test
    void projectMemberIdentityCannotMoveHistoricalRowToAnotherProject() {
        var graph = fixture.projectGraph();
        transactions.executeWithoutResult(status ->
            jdbc.update(
                "insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                graph.projectId(),
                graph.memberId()
            )
        );
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status -> {
                long category = jdbc.queryForObject("select category_id from cf_project where id=?", Long.class, graph.projectId());
                long otherProject = jdbc.queryForObject(
                    "insert into cf_project(team_id,category_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                        "values (?,?,?,?,'DRAFT',current_date,current_date + 30,0,false) returning id",
                    Long.class,
                    graph.teamId(),
                    category,
                    "Other project " + java.util.UUID.randomUUID(),
                    "Description"
                );
                jdbc.update(
                    "update cf_project_member set project_id=? where project_id=? and user_id=?",
                    otherProject,
                    graph.projectId(),
                    graph.memberId()
                );
            })
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void physicalDeletionOfMembershipRowsIsForbidden() {
        var graph = fixture.projectGraph();
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update("delete from cf_team_member where team_id=? and user_id=?", graph.teamId(), graph.memberId())
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
        transactions.executeWithoutResult(status ->
            jdbc.update(
                "insert into cf_project_member(project_id,user_id,joined_at) values (?,?,now())",
                graph.projectId(),
                graph.memberId()
            )
        );
        assertThatThrownBy(() ->
            transactions.executeWithoutResult(status ->
                jdbc.update("delete from cf_project_member where project_id=? and user_id=?", graph.projectId(), graph.memberId())
            )
        ).isInstanceOf(DataIntegrityViolationException.class);
    }
}
