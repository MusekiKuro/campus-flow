package com.campusflow.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campusflow.shared.ApiProblemAdvice;
import com.campusflow.shared.ApiProtocolProblemAdvice;
import jakarta.validation.constraints.Min;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

class ApiProblemMvcTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ApiProblemAdvice problems = new ApiProblemAdvice();
        mvc = MockMvcBuilders.standaloneSetup(new ProbeController())
            .setControllerAdvice(problems, new ApiProtocolProblemAdvice(problems))
            .build();
    }

    @Test
    void invalidNumericPathAndQueryReturnSafe400() throws Exception {
        mvc.perform(get("/api/_cf02/probe/not-a-number"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.code").value("request.invalid"))
            .andExpect(header().exists("X-Correlation-ID"));
        mvc.perform(get("/api/_cf02/probe/1").param("page", "not-a-number"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("request.invalid"));
    }

    @Test
    void missingRequiredParameterReturnsSafe400() throws Exception {
        mvc.perform(get("/api/_cf02/probe/1"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.code").value("request.invalid"));
    }

    @Test
    void methodSecurityDenialReturnsSafe403() throws Exception {
        mvc.perform(get("/api/_cf02/deny"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.code").value("action.forbidden"));
    }

    @Test
    void wrongMethodReturnsSafe405() throws Exception {
        mvc.perform(post("/api/_cf02/probe/1").param("page", "1"))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(jsonPath("$.status").value(405))
            .andExpect(jsonPath("$.code").value("request.methodNotAllowed"));
    }

    @Test
    void negativeQueryConstraintIsAFieldLevel400() throws Exception {
        mvc.perform(get("/api/_cf02/probe/1").param("page", "-1"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.code").value("request.validation"))
            .andExpect(jsonPath("$.fieldErrors[0].field").value("page"))
            .andExpect(jsonPath("$.fieldErrors[0].code").value("invalid"));
    }

    @Test
    void invalidControllerReturnValueIsASafe500() throws Exception {
        mvc.perform(get("/api/_cf02/invalid-return"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.status").value(500))
            .andExpect(jsonPath("$.code").value("internal.error"))
            .andExpect(jsonPath("$.detail").doesNotExist())
            .andExpect(jsonPath("$.parameters").isEmpty())
            .andExpect(jsonPath("$.fieldErrors").isEmpty());
    }

    @RestController
    static class ProbeController {

        @GetMapping("/api/_cf02/probe/{id}")
        long probe(@PathVariable long id, @RequestParam @Min(0) long page) {
            return id + page;
        }

        @GetMapping("/api/_cf02/invalid-return")
        @Min(10)
        long invalidReturn() {
            return 1;
        }

        @GetMapping("/api/_cf02/deny")
        void deny() {
            throw new AccessDeniedException("private security details");
        }
    }
}
