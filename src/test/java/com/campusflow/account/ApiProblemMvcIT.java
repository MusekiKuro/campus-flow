package com.campusflow.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campusflow.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE, printOnlyOnFailure = false)
@WithMockUser
@Import(ApiProblemMvcTest.ProbeController.class)
class ApiProblemMvcIT {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void springMvcAndSecurityPreserveSafe400403And405() throws Exception {
        mvc.perform(get("/api/_cf02/probe/bad")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("request.invalid"));
        mvc.perform(get("/api/_cf02/probe/1")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("request.invalid"));
        mvc.perform(get("/api/_cf02/probe/1").param("page", "-1"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("request.validation"))
            .andExpect(jsonPath("$.fieldErrors[0].field").value("page"));
        mvc.perform(get("/api/_cf02/invalid-return"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.code").value("internal.error"))
            .andExpect(jsonPath("$.detail").doesNotExist())
            .andExpect(jsonPath("$.fieldErrors").isEmpty());
        mvc.perform(get("/api/_cf02/deny")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("action.forbidden"));
        mvc.perform(post("/api/_cf02/probe/1").param("page", "1"))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(header().string("Allow", "GET"))
            .andExpect(jsonPath("$.status").value(405))
            .andExpect(jsonPath("$.code").value("request.methodNotAllowed"));
    }

    @Test
    @WithMockUser(authorities = "ROLE_ADMIN")
    void categoryUpdateReportsNestedInvalidFieldWithoutEchoingItsValue() throws Exception {
        String unique = "field400-" + UUID.randomUUID();
        long categoryId = jdbc.queryForObject(
            "insert into cf_category(name_kk,name_ru,name_en,active) values (?,?,?,true) returning id",
            Long.class, unique + "-kk", unique + "-ru", unique + "-en");
        String rejectedValue = "S".repeat(201);
        String body = "{\"nameKk\":\"Valid kk\",\"nameRu\":\"Valid ru\",\"nameEn\":\"" + rejectedValue +
            "\",\"active\":true,\"expectedVersion\":0}";

        var response = mvc.perform(put("/api/categories/{id}", categoryId)
                .contentType("application/json").content(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("request.validation"))
            .andExpect(jsonPath("$.fieldErrors[0].field").value("nameEn"))
            .andExpect(jsonPath("$.fieldErrors[0].code").value("Size"))
            .andReturn().getResponse();
        org.assertj.core.api.Assertions.assertThat(response.getContentAsString()).doesNotContain(rejectedValue);
    }

    @Test
    @WithMockUser(authorities = "ROLE_ADMIN")
    void userFieldAndQueryValidationKeepNamedFields() throws Exception {
        String body = "{\"firstName\":\"" + "U".repeat(201) +
            "\",\"lastName\":\"Valid\",\"email\":\"field400@example.test\",\"password\":\"private-passphrase\",\"role\":\"STUDENT\",\"preferredLocale\":\"en\"}";
        var response = mvc.perform(post("/api/admin/users").contentType("application/json").content(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("request.validation"))
            .andExpect(jsonPath("$.fieldErrors[0].field").value("firstName"))
            .andExpect(jsonPath("$.fieldErrors[0].code").value("Size"))
            .andReturn().getResponse();
        org.assertj.core.api.Assertions.assertThat(response.getContentAsString()).doesNotContain("private-passphrase");
        mvc.perform(get("/api/admin/users").param("page", "-1"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("request.validation"))
            .andExpect(jsonPath("$.fieldErrors[0].field").value("page"));
    }
}
