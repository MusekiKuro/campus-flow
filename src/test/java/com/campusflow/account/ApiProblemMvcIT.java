package com.campusflow.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campusflow.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
@AutoConfigureMockMvc
@WithMockUser
@Import(ApiProblemMvcTest.ProbeController.class)
class ApiProblemMvcIT {

    @Autowired
    private MockMvc mvc;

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
}
