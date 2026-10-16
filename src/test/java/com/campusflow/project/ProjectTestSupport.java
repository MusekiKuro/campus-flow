package com.campusflow.project;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

final class ProjectTestSupport {
    private ProjectTestSupport() {}
    static long user(JdbcTemplate jdbc, String role) {
        long id = jdbc.queryForObject("insert into jhi_user(id,login,password_hash,first_name,last_name,activated,lang_key,created_by,created_date) " +
            "values(nextval('sequence_generator'),?,'x','Project','Tester',true,'en','system',now()) returning id",
            Long.class, "cf05-" + UUID.randomUUID());
        jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", id, role);
        return id;
    }
    static long team(JdbcTemplate jdbc, long leader) {
        long id = jdbc.queryForObject("insert into cf_team(name,description,created_by_user_id,updated_by_user_id) " +
            "values (?,'Description',?,?) returning id", Long.class, "CF05 " + UUID.randomUUID(), leader, leader);
        jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'LEADER',now())", id, leader);
        return id;
    }
    static void teamMember(JdbcTemplate jdbc, long teamId, long user) {
        jdbc.update("insert into cf_team_member(team_id,user_id,role,joined_at) values (?,?,'MEMBER',now())", teamId, user);
    }
    static long category(JdbcTemplate jdbc) {
        String name = "CF05-" + UUID.randomUUID();
        return jdbc.queryForObject("insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id",
            Long.class, name + "-kk", name + "-ru", name + "-en");
    }
    static Actor actor(long id, GlobalRole role) { return new Actor(id, role, UUID.randomUUID()); }
}
