package com.campusflow.team;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.TeamRole;
import com.campusflow.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TeamService {

    private final JdbcTemplate jdbc;

    public TeamService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamDTO create(Actor actor, TeamDraft draft) {
        String name = text(draft.name(), 200);
        String description = text(draft.description(), 10000);
        // Insert first: new Team cannot be visible to another transaction. Acquiring User first
        // would create the opposite lock order to every existing-Team workflow.
        long teamId = jdbc.queryForObject("insert into cf_team(name,description) values (?,?) returning id", Long.class, name, description);
        lockUsers(actor.userId());
        requireStudent(actor);
        jdbc.update(
            "update cf_team set created_by_user_id=?,updated_by_user_id=?,updated_at=now() where id=?",
            actor.userId(),
            actor.userId(),
            teamId
        );
        jdbc.update(
            "insert into cf_team_member(team_id,user_id,role,joined_at,created_by_user_id) values (?,?,'LEADER',now(),?)",
            teamId,
            actor.userId(),
            actor.userId()
        );
        return rawTeam(teamId);
    }

    @Transactional(readOnly = true)
    public TeamDTO get(Actor actor, long teamId) {
        requireCurrent(actor);
        requireRead(actor, teamId);
        return rawTeam(teamId);
    }

    @Transactional(readOnly = true)
    public List<TeamDTO> list(Actor actor) {
        requireCurrent(actor);
        return jdbc
            .queryForList(
                "select t.id from cf_team t where t.closed_at is null and t.deleted_at is null and (" +
                    "?='ADMIN' or exists(select 1 from cf_team_member m where m.team_id=t.id and m.user_id=? and m.left_at is null) " +
                    "or (?='MENTOR' and exists(select 1 from cf_project p where p.team_id=t.id and p.mentor_id=? and p.deleted_at is null))) " +
                    "order by t.id",
                Long.class,
                actor.role().name(),
                actor.userId(),
                actor.role().name(),
                actor.userId()
            )
            .stream()
            .map(this::rawTeam)
            .toList();
    }

    @Transactional(readOnly = true)
    public List<TeamDTO> adminList(Actor actor, String search) {
        requireCurrent(actor);
        if (actor.role() != GlobalRole.ADMIN) throw ApiException.forbidden();
        String query = search == null ? "" : search.strip();
        if (query.length() > 200) throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        String sql = "select id from cf_team where deleted_at is null";
        if (!query.isEmpty()) {
            sql += " and lower(name) like ? escape '\\'";
            String pattern = "%" + query.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            return jdbc
                .queryForList(sql + " order by id", Long.class, pattern)
                .stream()
                .map(this::rawTeam)
                .toList();
        }
        return jdbc
            .queryForList(sql + " order by id", Long.class)
            .stream()
            .map(this::rawTeam)
            .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TeamDTO update(Actor actor, long teamId, TeamUpdateRequest change) {
        String name = text(change.name(), 200);
        String description = text(change.description(), 10000);
        lockOpenTeam(teamId);
        lockUsers(actor.userId());
        requireStudent(actor);
        requireLeader(teamId, actor.userId());
        long version = rawTeam(teamId).version();
        if (version != change.expectedVersion()) throw ApiException.conflict("version.conflict");
        jdbc.update(
            "update cf_team set name=?,description=?,updated_at=now(),updated_by_user_id=?,version=version+1 where id=?",
            name,
            description,
            actor.userId(),
            teamId
        );
        return rawTeam(teamId);
    }

    @Transactional(readOnly = true)
    public List<TeamMemberDTO> members(Actor actor, long teamId) {
        requireCurrent(actor);
        requireRead(actor, teamId);
        return jdbc.query(
            "select m.id,m.team_id,m.role,m.joined_at,m.version,u.id user_id,u.first_name,u.last_name " +
                "from cf_team_member m join jhi_user u on u.id=m.user_id " +
                "where m.team_id=? and m.left_at is null order by m.id",
            (rs, row) ->
                new TeamMemberDTO(
                    rs.getLong("id"),
                    rs.getLong("team_id"),
                    new UserSummaryDTO(rs.getLong("user_id"), safe(rs.getString("first_name")), safe(rs.getString("last_name"))),
                    TeamRole.valueOf(rs.getString("role")),
                    instant(rs, "joined_at"),
                    rs.getLong("version")
                ),
            teamId
        );
    }

    @Transactional(readOnly = true)
    public PageTeamCardDTO catalog(Actor actor, int page, int size, String search) {
        String locale = requireCurrent(actor);
        if (page < 0 || size < 1 || size > 100) throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        String query = search == null ? "" : search.strip();
        if (query.length() > 200) throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        // Search matches only data represented on a public card, in any supported
        // category language. Project text and contacts cannot affect hit counts.
        String where =
            " from cf_team t where t.closed_at is null and t.deleted_at is null and (" +
            "lower(t.name) like ? escape '\\' " +
            "or exists(select 1 from cf_team_member m join jhi_user u on u.id=m.user_id " +
            "where m.team_id=t.id and m.left_at is null " +
            "and lower(concat_ws(' ',u.first_name,u.last_name)) like ? escape '\\') " +
            "or exists(select 1 from cf_project p join cf_category c on c.id=p.category_id " +
            "where p.team_id=t.id and p.deleted_at is null and (lower(c.name_kk) like ? escape '\\' " +
            "or lower(c.name_ru) like ? escape '\\' or lower(c.name_en) like ? escape '\\')) " +
            "or exists(select 1 from cf_project p join jhi_user u on u.id=p.mentor_id " +
            "where p.team_id=t.id and p.deleted_at is null " +
            "and lower(concat_ws(' ',u.first_name,u.last_name)) like ? escape '\\'))";
        String pattern = "%" + query.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        long total = jdbc.queryForObject("select count(*)" + where, Long.class, pattern, pattern, pattern, pattern, pattern, pattern);
        long offset = (long) page * size;
        if (offset > Integer.MAX_VALUE) return new PageTeamCardDTO(List.of(), page, size, total, (int) ((total + size - 1) / size));
        List<Long> ids = jdbc.queryForList(
            "select t.id" + where + " order by t.id limit ? offset ?",
            Long.class,
            pattern,
            pattern,
            pattern,
            pattern,
            pattern,
            pattern,
            size,
            offset
        );
        List<TeamCardDTO> cards = ids
            .stream()
            .map(id -> card(id, locale))
            .toList();
        return new PageTeamCardDTO(cards, page, size, total, (int) ((total + size - 1) / size));
    }

    private TeamCardDTO card(long id, String locale) {
        String name = jdbc.queryForObject("select name from cf_team where id=?", String.class, id);
        List<String> names = jdbc.queryForList(
            "select concat_ws(' ',nullif(btrim(u.first_name),''),nullif(btrim(u.last_name),'')) " +
                "from cf_team_member m join jhi_user u on u.id=m.user_id " +
                "where m.team_id=? and m.left_at is null order by m.id",
            String.class,
            id
        );
        String field = switch (locale) {
            case "ru" -> "name_ru";
            case "en" -> "name_en";
            default -> "name_kk";
        };
        List<String> categories = jdbc.queryForList(
            "select distinct c." +
                field +
                " from cf_project p join cf_category c on c.id=p.category_id " +
                "where p.team_id=? and p.deleted_at is null order by c." +
                field,
            String.class,
            id
        );
        List<String> mentors = jdbc.queryForList(
            "select distinct concat_ws(' ',nullif(btrim(u.first_name),''),nullif(btrim(u.last_name),'')) as name " +
                "from cf_project p join jhi_user u on u.id=p.mentor_id " +
                "where p.team_id=? and p.deleted_at is null and p.mentor_id is not null order by name",
            String.class,
            id
        );
        boolean completed = Boolean.TRUE.equals(
            jdbc.queryForObject(
                "select exists(select 1 from cf_project p where p.team_id=? and p.deleted_at is null) " +
                    "and not exists(select 1 from cf_project p where p.team_id=? and p.deleted_at is null and p.status<>'COMPLETED')",
                Boolean.class,
                id,
                id
            )
        );
        return new TeamCardDTO(
            id,
            name,
            names,
            names.size(),
            categories,
            mentors,
            completed ? TeamActivity.COMPLETED : TeamActivity.ACTIVE
        );
    }

    TeamDTO rawTeam(long teamId) {
        return jdbc.query(
            "select t.id,t.name,t.description,t.version,t.created_at,t.closed_at," +
                "(select m.user_id from cf_team_member m where m.team_id=t.id and m.role='LEADER' and m.left_at is null) leader_id," +
                "(select count(*) from cf_team_member m where m.team_id=t.id and m.left_at is null) member_count " +
                "from cf_team t where t.id=? and t.deleted_at is null",
            rs ->
                rs.next()
                    ? new TeamDTO(
                          rs.getLong("id"),
                          rs.getString("name"),
                          rs.getString("description"),
                          (Long) rs.getObject("leader_id"),
                          rs.getInt("member_count"),
                          rs.getLong("version"),
                          instant(rs, "created_at"),
                          instant(rs, "closed_at")
                      )
                    : null,
            teamId
        );
    }

    void lockOpenTeam(long teamId) {
        Boolean found = jdbc.query(
            "select closed_at,deleted_at from cf_team where id=? for update",
            rs -> rs.next() && rs.getTimestamp("closed_at") == null && rs.getTimestamp("deleted_at") == null,
            teamId
        );
        if (!Boolean.TRUE.equals(found)) throw ApiException.notFound();
    }

    void lockUsers(long... userIds) {
        java.util.Arrays.stream(userIds)
            .distinct()
            .sorted()
            .forEach(id -> {
                Integer count = jdbc.query("select id from jhi_user where id=? for update", rs -> rs.next() ? 1 : 0, id);
                if (count == 0) throw ApiException.notFound();
            });
    }

    void requireStudent(Actor actor) {
        requireCurrent(actor);
        if (actor.role() != GlobalRole.STUDENT) throw ApiException.forbidden();
        Boolean student = jdbc.queryForObject("select cf_is_student(?)", Boolean.class, actor.userId());
        if (!Boolean.TRUE.equals(student)) throw ApiException.unauthorized();
    }

    String requireCurrent(Actor actor) {
        return jdbc.query(
            "select u.activated,u.deleted_at,u.lang_key," +
                "exists(select 1 from jhi_user_authority a where a.user_id=u.id and a.authority_name=?) role_valid " +
                "from jhi_user u where u.id=?",
            rs -> {
                if (
                    !rs.next() || !rs.getBoolean("activated") || rs.getTimestamp("deleted_at") != null || !rs.getBoolean("role_valid")
                ) throw ApiException.unauthorized();
                return switch (safe(rs.getString("lang_key"))) {
                    case "ru" -> "ru";
                    case "en" -> "en";
                    default -> "kk";
                };
            },
            actor.role() == GlobalRole.STUDENT ? "ROLE_USER" : "ROLE_" + actor.role().name(),
            actor.userId()
        );
    }

    void requireLeader(long teamId, long actorId) {
        Boolean found = jdbc.queryForObject(
            "select exists(select 1 from cf_team_member where team_id=? and user_id=? and role='LEADER' and left_at is null)",
            Boolean.class,
            teamId,
            actorId
        );
        if (!Boolean.TRUE.equals(found)) {
            if (isCurrentMember(teamId, actorId)) throw ApiException.forbidden();
            throw ApiException.notFound();
        }
    }

    private boolean isCurrentMember(long teamId, long actorId) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "select exists(select 1 from cf_team_member where team_id=? and user_id=? and left_at is null)",
                Boolean.class,
                teamId,
                actorId
            )
        );
    }

    void requireMember(long teamId, long actorId) {
        Boolean found = jdbc.queryForObject(
            "select exists(select 1 from cf_team t join cf_team_member m on m.team_id=t.id " +
                "where t.id=? and m.user_id=? and m.left_at is null and t.deleted_at is null and t.closed_at is null)",
            Boolean.class,
            teamId,
            actorId
        );
        if (!Boolean.TRUE.equals(found)) throw ApiException.notFound();
    }

    private void requireRead(Actor actor, long teamId) {
        Boolean found = jdbc.queryForObject(
            "select exists(select 1 from cf_team t where t.id=? and t.deleted_at is null and t.closed_at is null and (" +
                "? in ('ADMIN','HEAD') or exists(select 1 from cf_team_member m where m.team_id=t.id and m.user_id=? and m.left_at is null) " +
                "or (?='MENTOR' and exists(select 1 from cf_project p where p.team_id=t.id and p.mentor_id=? and p.deleted_at is null))))",
            Boolean.class,
            teamId,
            actor.role().name(),
            actor.userId(),
            actor.role().name(),
            actor.userId()
        );
        if (!Boolean.TRUE.equals(found)) throw ApiException.notFound();
    }

    static String text(String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) throw new ApiException(
            HttpStatus.BAD_REQUEST,
            "request.validation"
        );
        return value.strip();
    }

    static String safe(String value) {
        return Objects.toString(value, "");
    }

    static Instant instant(ResultSet rs, String field) throws SQLException {
        var timestamp = rs.getTimestamp(field);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
