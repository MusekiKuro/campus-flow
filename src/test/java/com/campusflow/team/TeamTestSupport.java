package com.campusflow.team;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

final class TeamTestSupport {
    private TeamTestSupport() {}

    static long student(JdbcTemplate jdbc, String first, String last, String locale) {
        return user(jdbc, first, last, locale, "ROLE_USER", true);
    }

    static long user(JdbcTemplate jdbc, String first, String last, String locale, String authority, boolean active) {
        long id = jdbc.queryForObject(
            "insert into jhi_user(id,login,password_hash,first_name,last_name,activated,lang_key,created_by,created_date) " +
                "values (nextval('sequence_generator'),?,?,?,?,?,?,'system',now()) returning id",
            Long.class, "cf-" + UUID.randomUUID(), "x".repeat(60), first, last, active, locale
        );
        jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,?)", id, authority);
        return id;
    }

    static Actor actor(long id) { return new Actor(id, GlobalRole.STUDENT, UUID.randomUUID()); }
    static Actor actor(long id, GlobalRole role) { return new Actor(id, role, UUID.randomUUID()); }
}
