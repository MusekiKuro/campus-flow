package com.campusflow.milestone;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusflow.IntegrationTest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
class MilestoneTemplateIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    PasswordEncoder passwords;

    MilestoneTestSupport f;

    @BeforeEach
    void fixtures() {
        f = new MilestoneTestSupport(mvc, json, jdbc, tx, passwords);
    }

    @Test
    void onlyAdminManagesTemplatesAndEveryoneReadsActiveOnes() throws Exception {
        var admin = f.session("ROLE_ADMIN");
        var mentor = f.session("ROLE_MENTOR");
        var student = f.session("ROLE_USER");
        assertThat(send(mentor, "POST", "/api/milestone-templates", template(null, true)).getStatus()).isEqualTo(403);
        assertThat(send(student, "POST", "/api/milestone-templates", template(null, true)).getStatus()).isEqualTo(403);
        var active = body(send(admin, "POST", "/api/milestone-templates", template(null, true)), 201);
        var hidden = body(send(admin, "POST", "/api/milestone-templates", template(null, false)), 201);
        assertThat(active.path("items")).hasSize(2);
        assertThat(send(student, "GET", "/api/milestone-templates/" + active.path("id").asLong(), null).getStatus()).isEqualTo(200);
        assertThat(send(student, "GET", "/api/milestone-templates/" + hidden.path("id").asLong(), null).getStatus()).isEqualTo(404);
        var studentList = body(send(student, "GET", "/api/milestone-templates", null), 200);
        assertThat(ids(studentList)).contains(active.path("id").asLong()).doesNotContain(hidden.path("id").asLong());
        var adminList = body(send(admin, "GET", "/api/milestone-templates", null), 200);
        assertThat(ids(adminList)).contains(active.path("id").asLong(), hidden.path("id").asLong());
        assertThat(
            send(student, "PUT", "/api/milestone-templates/" + active.path("id").asLong(), update(null, true, 0)).getStatus()
        ).isEqualTo(403);
        var updated = body(send(admin, "PUT", "/api/milestone-templates/" + active.path("id").asLong(), update(null, true, 0)), 200);
        assertThat(updated.path("version").asLong()).isEqualTo(1);
        assertThat(
            send(admin, "PUT", "/api/milestone-templates/" + active.path("id").asLong(), update(null, true, 0)).getStatus()
        ).isEqualTo(409);
        assertThat(
            send(mentor, "DELETE", "/api/milestone-templates/" + active.path("id").asLong() + "?expectedVersion=1", null).getStatus()
        ).isEqualTo(403);
        assertThat(
            send(admin, "DELETE", "/api/milestone-templates/" + active.path("id").asLong() + "?expectedVersion=1", null).getStatus()
        ).isEqualTo(204);
    }

    @Test
    void leaderAppliesTemplateKeepingExistingStagesAndWritingHistory() throws Exception {
        var admin = f.session("ROLE_ADMIN");
        var leader = f.session("ROLE_USER");
        var mentor = f.session("ROLE_MENTOR");
        var project = f.project(leader, mentor, "IN_PROGRESS", LocalDate.now(ZoneId.of("Asia/Almaty")).plusDays(40).toString());
        long existing = body(
            send(
                leader,
                "POST",
                "/api/milestones",
                Map.of(
                    "projectId",
                    project.id(),
                    "title",
                    "Old",
                    "description",
                    "Old stage",
                    "deadline",
                    LocalDate.now(ZoneId.of("Asia/Almaty")).plusDays(5).toString()
                )
            ),
            201
        )
            .path("id")
            .asLong();
        long templateId = body(send(admin, "POST", "/api/milestone-templates", template(null, true)), 201)
            .path("id")
            .asLong();
        var preview = body(
            send(
                leader,
                "GET",
                "/api/projects/" + project.id() + "/milestones/template-preview?templateId=" + templateId + "&locale=ru",
                null
            ),
            200
        );
        assertThat(preview.path("items")).hasSize(2);
        assertThat(preview.path("items").get(0).path("title").asText()).isEqualTo("Этап 1");
        var applied = body(
            send(
                leader,
                "POST",
                "/api/projects/" + project.id() + "/milestones/apply-template",
                Map.of("templateId", templateId, "locale", "en")
            ),
            201
        );
        assertThat(applied).hasSize(2);
        assertThat(applied.get(0).path("title").asText()).isEqualTo("Stage 1");
        assertThat(applied.get(0).path("status").asText()).isEqualTo("NOT_STARTED");
        assertThat(
            jdbc.queryForObject("select count(*) from cf_milestone where project_id=? and deleted_at is null", Long.class, project.id())
        ).isEqualTo(3);
        assertThat(
            jdbc.queryForObject("select count(*) from cf_milestone where id=? and deleted_at is null", Long.class, existing)
        ).isEqualTo(1);
        assertThat(
            jdbc.queryForObject(
                "select count(*) from cf_milestone_history where project_id=? and event_type='CREATED'",
                Long.class,
                project.id()
            )
        ).isEqualTo(3);
        LocalDate deadline = LocalDate.parse(applied.get(1).path("deadline").asText());
        assertThat(deadline).isBetween(
            LocalDate.now(ZoneId.of("Asia/Almaty")).minusDays(1),
            LocalDate.parse(jdbc.queryForObject("select deadline::text from cf_project where id=?", String.class, project.id()))
        );
    }

    @Test
    void applyIsForbiddenForNonLeadersAndWrongStatuses() throws Exception {
        var admin = f.session("ROLE_ADMIN");
        var leader = f.session("ROLE_USER");
        var member = f.session("ROLE_USER");
        var mentor = f.session("ROLE_MENTOR");
        String deadline = LocalDate.now(ZoneId.of("Asia/Almaty")).plusDays(20).toString();
        var project = f.project(leader, mentor, "IN_PROGRESS", deadline);
        f.member(project, member, true);
        long templateId = body(send(admin, "POST", "/api/milestone-templates", template(null, true)), 201)
            .path("id")
            .asLong();
        var request = Map.of("templateId", templateId, "locale", "kk");
        String path = "/api/projects/" + project.id() + "/milestones/apply-template";
        assertThat(send(member, "POST", path, request).getStatus()).isEqualTo(403);
        assertThat(send(mentor, "POST", path, request).getStatus()).isEqualTo(403);
        assertThat(send(admin, "POST", path, request).getStatus()).isEqualTo(403);
        for (String status : List.of("SUBMITTED", "REVIEW", "COMPLETED")) {
            var locked = f.project(leader, mentor, status, deadline);
            assertThat(send(leader, "POST", "/api/projects/" + locked.id() + "/milestones/apply-template", request).getStatus())
                .as(status)
                .isEqualTo(409);
        }
        for (String status : List.of("DRAFT", "APPROVED")) {
            var open = f.project(leader, mentor, status, deadline);
            assertThat(send(leader, "POST", "/api/projects/" + open.id() + "/milestones/apply-template", request).getStatus())
                .as(status)
                .isEqualTo(201);
        }
        assertThat(send(leader, "POST", path, Map.of("templateId", templateId, "locale", "de")).getStatus()).isEqualTo(400);
    }

    @Test
    void closeDeadlineClampsAllDatesAndCategoryTemplatesMustMatch() throws Exception {
        var admin = f.session("ROLE_ADMIN");
        var leader = f.session("ROLE_USER");
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Almaty"));
        var project = f.project(leader, null, "DRAFT", today.plusDays(2).toString());
        long general = body(send(admin, "POST", "/api/milestone-templates", template(null, true)), 201)
            .path("id")
            .asLong();
        var applied = body(
            send(
                leader,
                "POST",
                "/api/projects/" + project.id() + "/milestones/apply-template",
                Map.of("templateId", general, "locale", "en")
            ),
            201
        );
        for (JsonNode milestone : applied) {
            assertThat(LocalDate.parse(milestone.path("deadline").asText())).isBetween(today.minusDays(1), today.plusDays(2));
        }
        assertThat(send(admin, "POST", "/api/milestone-templates", template(project.categoryId() + 100_000, true)).getStatus()).isEqualTo(
            400
        );
        long own = body(send(admin, "POST", "/api/milestone-templates", template(project.categoryId(), true)), 201)
            .path("id")
            .asLong();
        assertThat(
            send(
                leader,
                "POST",
                "/api/projects/" + project.id() + "/milestones/apply-template",
                Map.of("templateId", own, "locale", "en")
            ).getStatus()
        ).isEqualTo(201);
        long otherCategory = jdbc.queryForObject(
            "insert into cf_category(name_kk,name_ru,name_en,active) " +
                "values ('o-kk-'||gen_random_uuid(),'o-ru-'||gen_random_uuid(),'o-en-'||gen_random_uuid(),true) returning id",
            Long.class
        );
        System.out.println(
            "DIAG-TPL cat=" +
                otherCategory +
                " exists=" +
                jdbc.queryForObject(
                    "select exists(select 1 from cf_category where id=? and deleted_at is null)",
                    Boolean.class,
                    otherCategory
                ) +
                " payload=" +
                json.writeValueAsString(template(otherCategory, true))
        );
        long other = body(send(admin, "POST", "/api/milestone-templates", template(otherCategory, true)), 201)
            .path("id")
            .asLong();
        assertThat(
            send(
                leader,
                "POST",
                "/api/projects/" + project.id() + "/milestones/apply-template",
                Map.of("templateId", other, "locale", "en")
            ).getStatus()
        ).isEqualTo(409);
    }

    private static List<Long> ids(JsonNode array) {
        var result = new java.util.ArrayList<Long>();
        array.forEach(node -> result.add(node.path("id").asLong()));
        return result;
    }

    private static Map<String, Object> item(int n, int percent) {
        return Map.of(
            "titleKk",
            "Кезең " + n,
            "titleRu",
            "Этап " + n,
            "titleEn",
            "Stage " + n,
            "descriptionEn",
            "Description " + n,
            "relativePercent",
            percent
        );
    }

    private static Map<String, Object> template(Long categoryId, boolean active) {
        var map = new java.util.LinkedHashMap<String, Object>();
        if (categoryId != null) map.put("categoryId", categoryId);
        map.put("nameKk", "Үлгі");
        map.put("nameRu", "Шаблон");
        map.put("nameEn", "Template");
        map.put("active", active);
        map.put("items", List.of(item(1, 30), item(2, 100)));
        return map;
    }

    private static Map<String, Object> update(Long categoryId, boolean active, long version) {
        var map = new java.util.LinkedHashMap<>(template(categoryId, active));
        map.put("nameEn", "Template v2");
        map.put("expectedVersion", version);
        return map;
    }

    private JsonNode body(MockHttpServletResponse response, int status) throws Exception {
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
        return json.readTree(response.getContentAsString());
    }

    private MockHttpServletResponse send(MilestoneTestSupport.Session user, String method, String path, Object payload) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
            org.springframework.http.HttpMethod.valueOf(method),
            path
        ).header("Authorization", user.authorization());
        if (payload != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload));
        return mvc.perform(request).andReturn().getResponse();
    }
}
