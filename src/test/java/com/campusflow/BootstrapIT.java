package com.campusflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campusflow.security.AuthoritiesConstants;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@IntegrationTest
@TestPropertySource(properties = "springdoc.api-docs.enabled=true")
class BootstrapIT {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Test
    @WithMockUser(authorities = AuthoritiesConstants.ADMIN)
    void loadsContextAndMigratesPostgres() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
        }
        assertThat(jdbcTemplate.queryForObject("select current_database()", String.class)).isEqualTo("campusflow");
        assertThat(jdbcTemplate.queryForObject("select count(*) from databasechangelog", Integer.class)).isPositive();
        assertThat(jdbcTemplate.queryForObject("select to_regclass('public.jhi_user')", String.class)).isEqualTo("jhi_user");

        mockMvc.perform(get("/api/admin/users")).andExpect(status().isOk());
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andExpect(jsonPath("$.openapi").isString());
    }

    @Test
    void protectedApiRejectsAnonymous() throws Exception {
        mockMvc.perform(get("/api/admin/users").with(anonymous())).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/v3/api-docs").with(anonymous())).andExpect(status().isUnauthorized());
    }
}
