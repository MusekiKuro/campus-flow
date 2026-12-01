package com.campusflow.showcase;

import com.campusflow.shared.ApiProblem;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

/** Throttles anonymous GET /api/public/showcase/** per client address before any handler or database work. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 11)
final class ShowcaseRateLimitFilter extends OncePerRequestFilter {

    private static final String CLIENT_HEADER = "X-CampusFlow-Client-IP";
    private static final String PREFIX = "/api/public/showcase";
    private final ObjectMapper mapper;
    private final ShowcaseRateLimiter limiter;
    private final boolean trustedProxy;

    @Autowired
    ShowcaseRateLimitFilter(
        ObjectMapper mapper,
        Clock clock,
        @Value("${campusflow.showcase.rate-limit.per-minute:120}") int perMinute,
        @Value("${campusflow.showcase.rate-limit.capacity:10000}") int capacity,
        @Value("${campusflow.auth.rate-limit.trusted-proxy:false}") boolean trustedProxy
    ) {
        this(mapper, new ShowcaseRateLimiter(clock, perMinute, capacity), trustedProxy);
    }

    ShowcaseRateLimitFilter(ObjectMapper mapper, ShowcaseRateLimiter limiter, boolean trustedProxy) {
        this.mapper = mapper;
        this.limiter = limiter;
        this.trustedProxy = trustedProxy;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = path(request);
        return !"GET".equals(request.getMethod()) || !(path.equals(PREFIX) || path.startsWith(PREFIX + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        String address = normalizedAddress(request.getRemoteAddr());
        if (trustedProxy && request.getHeaders(CLIENT_HEADER).hasMoreElements()) {
            var headers = request.getHeaders(CLIENT_HEADER);
            String normalized = normalizedAddress(headers.nextElement());
            if (!headers.hasMoreElements() && !"unknown".equals(normalized)) address = normalized;
        }
        var decision = limiter.allow(address);
        if (decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        String correlationId = UUID.randomUUID().toString();
        response.setStatus(429);
        response.setHeader("Retry-After", Long.toString(decision.retryAfterSeconds()));
        response.setHeader("X-Correlation-ID", correlationId);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), new ApiProblem(429, "showcase.rateLimited", Map.of(), List.of(), correlationId));
    }

    private static String normalizedAddress(String value) {
        if (value == null || value.length() > 45 || !value.matches("[0-9A-Fa-f:.]+")) return "unknown";
        if (!value.contains(":") && !value.matches("[0-9.]+")) return "unknown";
        try {
            return InetAddress.getByName(value).getHostAddress();
        } catch (UnknownHostException ignored) {
            return "unknown";
        }
    }

    private static String path(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        return servletPath == null || servletPath.isEmpty()
            ? request.getRequestURI().substring(request.getContextPath().length())
            : servletPath;
    }
}
