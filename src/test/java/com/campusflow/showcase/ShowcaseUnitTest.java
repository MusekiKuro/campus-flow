package com.campusflow.showcase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campusflow.shared.ApiException;
import com.campusflow.showcase.ShowcaseDtos.ShowcaseProjectDTO;
import java.lang.reflect.RecordComponent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

class ShowcaseUnitTest {

    @ParameterizedTest
    @ValueSource(
        strings = {
            "javascript:alert(1)",
            "JAVASCRIPT:alert(1)",
            "data:text/html;base64,PHNjcmlwdD4=",
            "http://example.com",
            "HTTPS://example.com",
            "//example.com",
            "https://",
            "https://user:pass@example.com",
            "https://example.com/a b",
            "https://example.com/\"onclick=1",
            "https://example.com/<script>",
            "https://example.com\\evil",
            "https://example.com/a\u0000b",
            "ftp://example.com",
            "https:/example.com",
        }
    )
    void urlPolicyRejectsUnsafeLinks(String value) {
        assertThat(ShowcaseUrlPolicy.isSafe(value)).isFalse();
        assertThatThrownBy(() -> ShowcaseUrlPolicy.normalize(value)).isInstanceOf(ApiException.class);
    }

    @Test
    void urlPolicyAcceptsPlainHttpsAndTreatsBlankAsAbsent() {
        assertThat(ShowcaseUrlPolicy.normalize("  https://demo.example.kz/app?x=1#top ")).isEqualTo("https://demo.example.kz/app?x=1#top");
        assertThat(ShowcaseUrlPolicy.normalize("   ")).isNull();
        assertThat(ShowcaseUrlPolicy.normalize(null)).isNull();
        assertThat(ShowcaseUrlPolicy.isSafe("https://" + "a".repeat(600))).isFalse();
    }

    @Test
    void publicProjectionContainsExactlyTheWhitelistedFields() {
        Set<String> fields = Arrays.stream(ShowcaseProjectDTO.class.getRecordComponents())
            .map(RecordComponent::getName)
            .collect(Collectors.toSet());
        assertThat(fields).containsExactlyInAnyOrder(
            "projectId",
            "title",
            "publicSummary",
            "category",
            "teamName",
            "members",
            "mentorName",
            "completedOn",
            "externalDemoUrl"
        );
    }

    @Test
    void rateLimitFilterThrottlesOnlyPublicShowcaseGets() throws Exception {
        var filter = new ShowcaseRateLimitFilter(
            new ObjectMapper(),
            new ShowcaseRateLimiter(Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC), 2, 100),
            false
        );
        assertThat(call(filter, "192.0.2.1", "GET", "/api/public/showcase", null).getStatus()).isEqualTo(200);
        assertThat(call(filter, "192.0.2.1", "GET", "/api/public/showcase/7", null).getStatus()).isEqualTo(200);
        var rejected = call(filter, "192.0.2.1", "GET", "/api/public/showcase", null);
        assertThat(rejected.getStatus()).isEqualTo(429);
        assertThat(Integer.parseInt(rejected.getHeader("Retry-After"))).isPositive();
        assertThat(call(filter, "192.0.2.2", "GET", "/api/public/showcase", null).getStatus()).isEqualTo(200);
        assertThat(call(filter, "192.0.2.1", "GET", "/api/projects/1", null).getStatus()).isEqualTo(200);
        assertThat(call(filter, "192.0.2.1", "POST", "/api/public/showcase", null).getStatus()).isEqualTo(200);
    }

    @Test
    void rateLimitFilterIgnoresSpoofedHeaderWithoutTrustedProxy() throws Exception {
        var limiter = new ShowcaseRateLimiter(Clock.systemUTC(), 1, 100);
        var direct = new ShowcaseRateLimitFilter(new ObjectMapper(), limiter, false);
        assertThat(call(direct, "192.0.2.1", "GET", "/api/public/showcase", "198.51.100.1").getStatus()).isEqualTo(200);
        assertThat(call(direct, "192.0.2.1", "GET", "/api/public/showcase", "198.51.100.2").getStatus()).isEqualTo(429);
        var proxied = new ShowcaseRateLimitFilter(new ObjectMapper(), new ShowcaseRateLimiter(Clock.systemUTC(), 1, 100), true);
        assertThat(call(proxied, "172.18.0.1", "GET", "/api/public/showcase", "198.51.100.1").getStatus()).isEqualTo(200);
        assertThat(call(proxied, "172.18.0.1", "GET", "/api/public/showcase", "198.51.100.2").getStatus()).isEqualTo(200);
        assertThat(call(proxied, "172.18.0.1", "GET", "/api/public/showcase", "198.51.100.1").getStatus()).isEqualTo(429);
    }

    @Test
    void limiterIsBoundedByCapacity() {
        var limiter = new ShowcaseRateLimiter(Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC), 5, 2);
        assertThat(limiter.allow("192.0.2.1").allowed()).isTrue();
        assertThat(limiter.allow("192.0.2.2").allowed()).isTrue();
        assertThat(limiter.allow("192.0.2.3").allowed()).isFalse();
    }

    private static MockHttpServletResponse call(ShowcaseRateLimitFilter filter, String remote, String method, String path, String forwarded)
        throws Exception {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.setRemoteAddr(remote);
        if (forwarded != null) request.addHeader("X-CampusFlow-Client-IP", forwarded);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> ((jakarta.servlet.http.HttpServletResponse) res).setStatus(200));
        return response;
    }
}
