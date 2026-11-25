package com.campusflow.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campusflow.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
@AutoConfigureMockMvc
@TestPropertySource(
    properties = {
        "campusflow.auth.rate-limit.login=2",
        "campusflow.auth.rate-limit.registration=1",
        "campusflow.auth.rate-limit.trusted-proxy=false",
    }
)
class AuthRateLimitIT {

    @Autowired
    MockMvc mvc;

    @Test
    void malformedBodiesCountAndSpoofedForwardedHeadersDoNotBypass() throws Exception {
        for (int index = 0; index < 2; index++) {
            mvc.perform(
                post("/api/auth/login")
                    .with(request -> {
                        request.setRemoteAddr("192.0.2.91");
                        return request;
                    })
                    .header("X-CampusFlow-Client-IP", "198.51.100." + index)
                    .header("X-Forwarded-For", "198.51.100." + index)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}")
            ).andExpect(status().isBadRequest());
        }
        mvc.perform(
            post("/api/auth/login")
                .with(request -> {
                    request.setRemoteAddr("192.0.2.91");
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
        )
            .andExpect(status().isTooManyRequests())
            .andExpect(header().exists("Retry-After"))
            .andExpect(jsonPath("$.code").value("auth.rateLimited"));
        mvc.perform(
            post("/api/auth/register")
                .with(request -> {
                    request.setRemoteAddr("192.0.2.91");
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
        ).andExpect(status().isBadRequest());
        mvc.perform(
            post("/api/auth/register")
                .with(request -> {
                    request.setRemoteAddr("192.0.2.91");
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
        )
            .andExpect(status().isTooManyRequests())
            .andExpect(header().exists("Retry-After"))
            .andExpect(jsonPath("$.code").value("auth.rateLimited"));
        mvc.perform(
            post("/api/auth/login")
                .with(request -> {
                    request.setRemoteAddr("192.0.2.92");
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
        ).andExpect(status().isBadRequest());
    }
}
