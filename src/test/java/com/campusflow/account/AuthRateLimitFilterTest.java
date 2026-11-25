package com.campusflow.account;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

class AuthRateLimitFilterTest {

    @Test
    void deploymentEnvironmentVariableResolvesToTrustedProxyProperty() {
        var environment = new SystemEnvironmentPropertySource("test", java.util.Map.of("CAMPUSFLOW_AUTH_RATE_LIMIT_TRUSTED_PROXY", "true"));
        assertEquals("true", environment.getProperty("campusflow.auth.rate-limit.trusted-proxy"));
    }

    @Test
    void limitsMalformedBodiesBeforeHandlerAndReturnsRetryHeader() throws Exception {
        var filter = new AuthRateLimitFilter(new ObjectMapper(), new AuthRateLimiter(Clock.systemUTC(), 1, 1, 100), false);
        assertEquals(200, call(filter, "192.0.2.1", "POST", "/api/auth/login", null).getStatus());
        var rejected = call(filter, "192.0.2.1", "POST", "/api/auth/login", null);
        assertEquals(429, rejected.getStatus());
        assertEquals("auth.rateLimited", new ObjectMapper().readTree(rejected.getContentAsByteArray()).path("code").asString());
        assertTrue(Integer.parseInt(rejected.getHeader("Retry-After")) > 0);
        assertEquals(200, call(filter, "192.0.2.1", "GET", "/api/auth/login", null).getStatus());
        assertEquals(200, call(filter, "192.0.2.1", "POST", "/api/auth/logout", null).getStatus());
    }

    @Test
    void ignoresSpoofedHeadersWithoutExplicitProxyMode() throws Exception {
        var filter = new AuthRateLimitFilter(new ObjectMapper(), new AuthRateLimiter(Clock.systemUTC(), 1, 1, 100), false);
        assertEquals(200, call(filter, "192.0.2.1", "POST", "/api/auth/login", "198.51.100.1").getStatus());
        assertEquals(429, call(filter, "192.0.2.1", "POST", "/api/auth/login", "198.51.100.2").getStatus());
    }

    @Test
    void usesTheOverwrittenProxyAddressOnlyInProxyMode() throws Exception {
        var filter = new AuthRateLimitFilter(new ObjectMapper(), new AuthRateLimiter(Clock.systemUTC(), 1, 1, 100), true);
        assertEquals(200, call(filter, "172.18.0.1", "POST", "/api/auth/login", "198.51.100.1").getStatus());
        assertEquals(200, call(filter, "172.18.0.1", "POST", "/api/auth/login", "198.51.100.2").getStatus());
        assertEquals(429, call(filter, "172.18.0.1", "POST", "/api/auth/login", "198.51.100.1").getStatus());
    }

    @Test
    void invalidOrDuplicateProxyHeadersFallBackToConnectionAddress() throws Exception {
        var filter = new AuthRateLimitFilter(new ObjectMapper(), new AuthRateLimiter(Clock.systemUTC(), 1, 1, 100), true);
        assertEquals(200, call(filter, "172.18.0.1", "POST", "/api/auth/login", "not-an-ip").getStatus());
        var request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setServletPath("/api/auth/login");
        request.setRemoteAddr("172.18.0.1");
        request.addHeader("X-CampusFlow-Client-IP", "198.51.100.1");
        request.addHeader("X-CampusFlow-Client-IP", "198.51.100.2");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {});
        assertEquals(429, response.getStatus());
    }

    @Test
    void encodedRouteUsesTheDecodedServletPath() throws Exception {
        var filter = new AuthRateLimitFilter(new ObjectMapper(), new AuthRateLimiter(Clock.systemUTC(), 1, 1, 100), false);
        assertEquals(200, call(filter, "192.0.2.1", "POST", "/api/auth/login", null).getStatus());
        var request = new MockHttpServletRequest("POST", "/api/auth/%6cogin");
        request.setServletPath("/api/auth/login");
        request.setRemoteAddr("192.0.2.1");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {});
        assertEquals(429, response.getStatus());
    }

    private MockHttpServletResponse call(AuthRateLimitFilter filter, String address, String method, String path, String proxyAddress)
        throws Exception {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.setRemoteAddr(address);
        if (proxyAddress != null) request.addHeader("X-CampusFlow-Client-IP", proxyAddress);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {});
        return response;
    }
}
