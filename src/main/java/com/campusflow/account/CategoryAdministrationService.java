package com.campusflow.account;

import com.campusflow.access.Actor;
import com.campusflow.domain.Category;
import com.campusflow.repository.CategoryRepository;
import com.campusflow.shared.ApiException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryAdministrationService {

    private final CategoryRepository categories;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    @PersistenceContext private EntityManager entityManager;

    public CategoryAdministrationService(CategoryRepository categories, JdbcTemplate jdbc, Clock clock) {
        this.categories = categories;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CategoryDTO> list(Boolean active) {
        return categories.findAll().stream()
            .filter(category -> category.getDeletedAt() == null)
            .filter(category -> active == null || category.getActive().equals(active))
            .sorted(Comparator.comparing(Category::getId))
            .map(this::dto)
            .toList();
    }

    @Transactional(readOnly = true)
    public CategoryDTO get(long id) {
        return dto(existing(id));
    }

    @Transactional
    public CategoryDTO create(Actor actor, CategoryDraft request) {
        Category category = new Category();
        applyNames(category, request.nameKk(), request.nameRu(), request.nameEn());
        category.setDescriptionKk(request.descriptionKk());
        category.setDescriptionRu(request.descriptionRu());
        category.setDescriptionEn(request.descriptionEn());
        category.setActive(true);
        category.setCreatedByUserId(actor.userId());
        category.setUpdatedByUserId(actor.userId());
        return dto(categories.saveAndFlush(category));
    }

    @Transactional
    public CategoryDTO update(Actor actor, long id, CategoryUpdateRequest request) {
        Category category = lockedExisting(id);
        version(category, request.expectedVersion());
        applyNames(category, request.nameKk(), request.nameRu(), request.nameEn());
        if (request.descriptionKk() != null) category.setDescriptionKk(request.descriptionKk());
        if (request.descriptionRu() != null) category.setDescriptionRu(request.descriptionRu());
        if (request.descriptionEn() != null) category.setDescriptionEn(request.descriptionEn());
        category.setActive(request.active());
        category.setUpdatedByUserId(actor.userId());
        return dto(categories.saveAndFlush(category));
    }

    @Transactional
    public void delete(Actor actor, long id, long expectedVersion) {
        Category category = lockedExisting(id);
        version(category, expectedVersion);
        Boolean usedByLiveProject = jdbc.queryForObject(
            "select exists(select 1 from cf_project where category_id=? and deleted_at is null)", Boolean.class, id
        );
        category.setUpdatedByUserId(actor.userId());
        if (Boolean.TRUE.equals(usedByLiveProject)) {
            category.setActive(false);
        } else {
            category.setDeletedAt(clock.instant());
            category.setDeletedByUserId(actor.userId());
            category.setDeletionReason("ADMIN deletion");
        }
        categories.saveAndFlush(category);
    }

    private Category existing(long id) {
        return categories.findById(id).filter(category -> category.getDeletedAt() == null).orElseThrow(ApiException::notFound);
    }

    private Category lockedExisting(long id) {
        Long found = jdbc.query("select id from cf_category where id=? for update", rs -> rs.next() ? rs.getLong(1) : null, id);
        if (found == null) throw ApiException.notFound();
        Category category = categories.findById(id).orElseThrow(ApiException::notFound);
        // A previously managed JPA instance may predate a waiting row lock.
        entityManager.refresh(category);
        if (category.getDeletedAt() != null) throw ApiException.notFound();
        return category;
    }

    private static void version(Category category, long expected) {
        if (!Objects.equals(category.getVersion(), expected)) throw ApiException.conflict("version.conflict");
    }

    private static void applyNames(Category category, String kk, String ru, String en) {
        category.setNameKk(kk.strip());
        category.setNameRu(ru.strip());
        category.setNameEn(en.strip());
    }

    private CategoryDTO dto(Category category) {
        return new CategoryDTO(category.getId(), category.getNameKk(), category.getNameRu(), category.getNameEn(),
            category.getDescriptionKk(), category.getDescriptionRu(), category.getDescriptionEn(),
            Boolean.TRUE.equals(category.getActive()), category.getVersion());
    }
}
