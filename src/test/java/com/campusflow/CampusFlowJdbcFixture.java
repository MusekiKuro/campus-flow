package com.campusflow;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Small PostgreSQL fixture for cross-table rules, with all related rows in one commit. */
@Component
public class CampusFlowJdbcFixture {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public CampusFlowJdbcFixture(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    public record ProjectGraph(long leaderId, long memberId, long outsiderId, long teamId, long projectId) {}

    public ProjectGraph projectGraph() {
        return transactions.execute(status -> {
            long leaderId = user("ROLE_USER");
            long memberId = user("ROLE_USER");
            long outsiderId = user("ROLE_USER");
            long teamId = jdbc.queryForObject(
                "insert into cf_team(name,description) values (?,?) returning id",
                Long.class,
                "Team " + UUID.randomUUID(),
                "Description"
            );
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?, 'LEADER',now())", teamId, leaderId);
            jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?, 'MEMBER',now())", teamId, memberId);
            long categoryId = jdbc.queryForObject(
                "insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id",
                Long.class,
                "Санат " + UUID.randomUUID(),
                "Категория " + UUID.randomUUID(),
                "Category " + UUID.randomUUID()
            );
            long projectId = jdbc.queryForObject(
                "insert into cf_project(team_id,category_id,title,description,status,start_date,deadline,submission_number,problem_flag) " +
                    "values (?,?,?,?,'DRAFT',current_date,current_date + 30,0,false) returning id",
                Long.class,
                teamId,
                categoryId,
                "Project " + UUID.randomUUID(),
                "Description"
            );
            return new ProjectGraph(leaderId, memberId, outsiderId, teamId, projectId);
        });
    }

    public long user(String role) {
        long id = jdbc.queryForObject(
            "insert into jhi_user(id,login,password_hash,activated,created_by,created_date) values (nextval('sequence_generator'),?,?,true,'system',now()) returning id",
            Long.class,
            "cf-" + UUID.randomUUID(),
            "x".repeat(60)
        );
        jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", id, role);
        return id;
    }
}
