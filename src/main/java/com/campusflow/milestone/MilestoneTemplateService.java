package com.campusflow.milestone;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.project.ProjectWriteGuard;
import com.campusflow.shared.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MilestoneTemplateService {

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    private final JdbcTemplate jdbc;
    private final ProjectWriteGuard guard;
    private final MilestoneAuditWriter audit;
    private final MilestoneService milestones;
    private final Clock clock;

    public MilestoneTemplateService(
        JdbcTemplate jdbc,
        ProjectWriteGuard guard,
        MilestoneAuditWriter audit,
        MilestoneService milestones,
        Clock clock
    ) {
        this.jdbc = jdbc;
        this.guard = guard;
        this.audit = audit;
        this.milestones = milestones;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<MilestoneTemplateDTO> list(Actor actor, Long categoryId, Boolean active) {
        boolean admin = actor.role() == GlobalRole.ADMIN;
        var sql = new StringBuilder("select * from cf_milestone_template t where 1=1");
        var args = new ArrayList<Object>();
        if (!admin) sql.append(" and t.active");
        else if (active != null) {
            sql.append(" and t.active=?");
            args.add(active);
        }
        if (categoryId != null) {
            sql.append(" and (t.category_id is null or t.category_id=?)");
            args.add(categoryId);
        }
        sql.append(" order by t.id");
        return jdbc
            .query(sql.toString(), (rs, i) -> header(rs), args.toArray())
            .stream()
            .map(this::withItems)
            .toList();
    }

    @Transactional(readOnly = true)
    public MilestoneTemplateDTO get(Actor actor, long id) {
        MilestoneTemplateDTO value = raw(id);
        if (value == null || (!value.active() && actor.role() != GlobalRole.ADMIN)) throw ApiException.notFound();
        return value;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MilestoneTemplateDTO create(Actor actor, MilestoneTemplateDraft draft) {
        requireCategory(draft.categoryId());
        long id = jdbc.queryForObject(
            "insert into cf_milestone_template(category_id,name_kk,name_ru,name_en," +
                "description_kk,description_ru,description_en,active,created_by_user_id,updated_by_user_id) " +
                "values (?,?,?,?,?,?,?,?,?,?) returning id",
            Long.class,
            draft.categoryId(),
            name(draft.nameKk()),
            name(draft.nameRu()),
            name(draft.nameEn()),
            optional(draft.descriptionKk()),
            optional(draft.descriptionRu()),
            optional(draft.descriptionEn()),
            draft.active(),
            actor.userId(),
            actor.userId()
        );
        insertItems(actor, id, draft.items());
        return raw(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MilestoneTemplateDTO update(Actor actor, long id, MilestoneTemplateUpdateRequest request) {
        long version = lock(id);
        if (version != request.expectedVersion()) throw ApiException.conflict("version.conflict");
        requireCategory(request.categoryId());
        jdbc.update(
            "update cf_milestone_template set category_id=?,name_kk=?,name_ru=?,name_en=?,description_kk=?," +
                "description_ru=?,description_en=?,active=?,version=version+1,updated_at=?,updated_by_user_id=? where id=?",
            request.categoryId(),
            name(request.nameKk()),
            name(request.nameRu()),
            name(request.nameEn()),
            optional(request.descriptionKk()),
            optional(request.descriptionRu()),
            optional(request.descriptionEn()),
            request.active(),
            Timestamp.from(clock.instant()),
            actor.userId(),
            id
        );
        jdbc.update("delete from cf_milestone_template_item where template_id=?", id);
        insertItems(actor, id, request.items());
        return raw(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Actor actor, long id, long expectedVersion) {
        if (lock(id) != expectedVersion) throw ApiException.conflict("version.conflict");
        // Applied milestones are independent copies, so a template can be removed outright.
        jdbc.update("delete from cf_milestone_template where id=?", id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MilestoneTemplatePreviewDTO preview(Actor actor, long projectId, long templateId, String locale) {
        return plan(actor, projectId, templateId, locale);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<MilestoneDTO> apply(Actor actor, long projectId, ApplyMilestoneTemplateRequest request) {
        var plan = plan(actor, projectId, request.templateId(), request.locale());
        List<MilestoneDTO> created = new ArrayList<>();
        for (var item : plan.items()) {
            long id = jdbc.queryForObject(
                "insert into cf_milestone(project_id,title,description,deadline,status," +
                    "created_by_user_id,updated_by_user_id) values (?,?,?,?,'NOT_STARTED',?,?) returning id",
                Long.class,
                projectId,
                item.title(),
                item.description(),
                item.deadline(),
                actor.userId(),
                actor.userId()
            );
            audit.write("CREATED", actor.userId(), null, null, audit.snapshot(id));
            created.add(milestones.raw(id));
        }
        return created;
    }

    private MilestoneTemplatePreviewDTO plan(Actor actor, long projectId, long templateId, String locale) {
        if (!List.of("kk", "ru", "en").contains(locale)) throw invalid();
        var project = guard.lockProject(projectId);
        guard.lockUsers(actor.userId());
        guard.requireLeader(actor, project);
        guard.requireEditable(project);
        MilestoneTemplateDTO template = raw(templateId);
        if (template == null || !template.active()) throw ApiException.notFound();
        if (template.categoryId() != null && template.categoryId() != project.categoryId()) throw ApiException.conflict("state.conflict");
        LocalDate deadline = jdbc.queryForObject("select deadline from cf_project where id=?", LocalDate.class, projectId);
        LocalDate today = clock.instant().atZone(ALMATY).toLocalDate();
        var dates = MilestoneTemplateScheduler.schedule(
            today,
            deadline,
            template.items().stream().map(MilestoneTemplateItemDTO::relativePercent).toList()
        );
        var items = new ArrayList<MilestoneTemplatePreviewItemDTO>();
        for (int i = 0; i < template.items().size(); i++) {
            var item = template.items().get(i);
            String title = localized(locale, item.titleKk(), item.titleRu(), item.titleEn());
            String description = localized(locale, item.descriptionKk(), item.descriptionRu(), item.descriptionEn());
            if (description == null || description.isBlank()) description = title;
            items.add(new MilestoneTemplatePreviewItemDTO(item.sortOrder(), title, description, item.relativePercent(), dates.get(i)));
        }
        return new MilestoneTemplatePreviewDTO(templateId, locale, today, deadline, items);
    }

    private static String localized(String locale, String kk, String ru, String en) {
        return switch (locale) {
            case "kk" -> kk;
            case "ru" -> ru;
            default -> en;
        };
    }

    private long lock(long id) {
        Long version = jdbc.query(
            "select version from cf_milestone_template where id=? for update",
            rs -> rs.next() ? rs.getLong(1) : null,
            id
        );
        if (version == null) throw ApiException.notFound();
        return version;
    }

    private void requireCategory(Long categoryId) {
        if (categoryId == null) return;
        Boolean exists = jdbc.queryForObject(
            "select exists(select 1 from cf_category where id=? and deleted_at is null)",
            Boolean.class,
            categoryId
        );
        if (!Boolean.TRUE.equals(exists)) throw invalid();
    }

    private void insertItems(Actor actor, long templateId, List<MilestoneTemplateItemRequest> items) {
        int order = 0;
        for (var item : items) {
            jdbc.update(
                "insert into cf_milestone_template_item(template_id,sort_order,title_kk,title_ru,title_en," +
                    "description_kk,description_ru,description_en,relative_percent,created_by_user_id,updated_by_user_id) " +
                    "values (?,?,?,?,?,?,?,?,?,?,?)",
                templateId,
                order++,
                name(item.titleKk()),
                name(item.titleRu()),
                name(item.titleEn()),
                optional(item.descriptionKk()),
                optional(item.descriptionRu()),
                optional(item.descriptionEn()),
                item.relativePercent(),
                actor.userId(),
                actor.userId()
            );
        }
    }

    private MilestoneTemplateDTO raw(long id) {
        var header = jdbc.query("select * from cf_milestone_template where id=?", (rs, i) -> header(rs), id);
        return header.isEmpty() ? null : withItems(header.get(0));
    }

    private MilestoneTemplateDTO withItems(MilestoneTemplateDTO header) {
        var items = jdbc.query(
            "select * from cf_milestone_template_item where template_id=? order by sort_order,id",
            (rs, i) ->
                new MilestoneTemplateItemDTO(
                    rs.getLong("id"),
                    rs.getInt("sort_order"),
                    rs.getString("title_kk"),
                    rs.getString("title_ru"),
                    rs.getString("title_en"),
                    rs.getString("description_kk"),
                    rs.getString("description_ru"),
                    rs.getString("description_en"),
                    rs.getInt("relative_percent")
                ),
            header.id()
        );
        return new MilestoneTemplateDTO(
            header.id(),
            header.categoryId(),
            header.nameKk(),
            header.nameRu(),
            header.nameEn(),
            header.descriptionKk(),
            header.descriptionRu(),
            header.descriptionEn(),
            header.active(),
            items,
            header.version(),
            header.createdAt(),
            header.updatedAt()
        );
    }

    private static MilestoneTemplateDTO header(ResultSet rs) throws SQLException {
        return new MilestoneTemplateDTO(
            rs.getLong("id"),
            (Long) rs.getObject("category_id"),
            rs.getString("name_kk"),
            rs.getString("name_ru"),
            rs.getString("name_en"),
            rs.getString("description_kk"),
            rs.getString("description_ru"),
            rs.getString("description_en"),
            rs.getBoolean("active"),
            List.of(),
            rs.getLong("version"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("updated_at").toInstant()
        );
    }

    private static String name(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 200) throw invalid();
        return value.strip();
    }

    private static String optional(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.strip();
        if (normalized.length() > 10000) throw invalid();
        return normalized;
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "request.validation");
    }
}
