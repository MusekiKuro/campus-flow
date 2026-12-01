package com.campusflow.config;

import static org.springframework.security.config.Customizer.withDefaults;

import com.campusflow.account.SessionGuard;
import com.campusflow.security.*;
import com.campusflow.shared.ApiProblem;
import com.campusflow.web.filter.SpaWebFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer.FrameOptionsConfig;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import tech.jhipster.config.JHipsterProperties;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableMethodSecurity(securedEnabled = true)
public class SecurityConfiguration {

    /**
     * The head of department is strictly read-only: every state-changing API call is refused with 403 before it reaches
     * a controller. Other roles are only required to be authenticated here; their own rules live in the services.
     */
    private static final AuthorizationManager<RequestAuthorizationContext> READ_ONLY_FOR_HEAD = (authentication, context) -> {
        Authentication current = authentication.get();
        boolean authenticated = current != null && current.isAuthenticated() && !(current instanceof AnonymousAuthenticationToken);
        boolean head =
            authenticated &&
            current
                .getAuthorities()
                .stream()
                .anyMatch(grant -> AuthoritiesConstants.HEAD.equals(grant.getAuthority()));
        return new AuthorizationDecision(authenticated && !head);
    };

    private final JHipsterProperties jHipsterProperties;
    private final SessionGuard sessionGuard;
    private final ObjectMapper objectMapper;

    public SecurityConfiguration(JHipsterProperties jHipsterProperties, SessionGuard sessionGuard, ObjectMapper objectMapper) {
        this.jHipsterProperties = jHipsterProperties;
        this.sessionGuard = sessionGuard;
        this.objectMapper = objectMapper;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) {
        http.cors(withDefaults())
            .csrf(csrf -> csrf.disable())
            .addFilterAfter(new SpaWebFilter(), BasicAuthenticationFilter.class)
            .headers(headers ->
                headers
                    .contentSecurityPolicy(csp -> csp.policyDirectives(jHipsterProperties.getSecurity().getContentSecurityPolicy()))
                    .frameOptions(FrameOptionsConfig::sameOrigin)
                    .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                    .permissionsPolicyHeader(permissions ->
                        permissions.policy(
                            "camera=(), fullscreen=(self), geolocation=(), gyroscope=(), magnetometer=(), microphone=(), midi=(), payment=(), sync-xhr=()"
                        )
                    )
            )
            .authorizeHttpRequests(authz ->
                // prettier-ignore
                authz
                    .requestMatchers("/index.html", "/*.js", "/*.txt", "/*.json", "/*.map", "/*.css").permitAll()
                    .requestMatchers("/*.ico", "/*.png", "/*.svg", "/*.webapp").permitAll()
                    .requestMatchers("/assets/**", "/content/**").permitAll()
                    .requestMatchers("/swagger-ui/**").permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/auth/invitation").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/public/showcase", "/api/public/showcase/**").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/admin/analytics/**", "/api/admin/exports/**").hasAnyAuthority(AuthoritiesConstants.ADMIN, AuthoritiesConstants.HEAD)
                    .requestMatchers("/api/admin/**").hasAuthority(AuthoritiesConstants.ADMIN)
                    .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
                    .requestMatchers(HttpMethod.PUT, "/api/account").authenticated()
                    .requestMatchers(HttpMethod.POST, "/api/notifications/*/read").authenticated()
                    .requestMatchers(HttpMethod.POST, "/api/**").access(READ_ONLY_FOR_HEAD)
                    .requestMatchers(HttpMethod.PUT, "/api/**").access(READ_ONLY_FOR_HEAD)
                    .requestMatchers(HttpMethod.PATCH, "/api/**").access(READ_ONLY_FOR_HEAD)
                    .requestMatchers(HttpMethod.DELETE, "/api/**").access(READ_ONLY_FOR_HEAD)
                    .requestMatchers("/api/**").authenticated()
                    .requestMatchers("/v3/api-docs/**").hasAuthority(AuthoritiesConstants.ADMIN)
                    .requestMatchers("/management/health").permitAll()
                    .requestMatchers("/management/health/**").permitAll()
                    .requestMatchers("/management/info").permitAll()
                    .requestMatchers("/management/prometheus").permitAll()
                    .requestMatchers("/management/**").hasAuthority(AuthoritiesConstants.ADMIN)
            )
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(this::unauthorized).accessDeniedHandler(this::forbidden))
            .oauth2ResourceServer(oauth2 ->
                oauth2
                    .authenticationEntryPoint(this::unauthorized)
                    .accessDeniedHandler(this::forbidden)
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(sessionGuard))
            );
        return http.build();
    }

    private void unauthorized(
        jakarta.servlet.http.HttpServletRequest request,
        jakarta.servlet.http.HttpServletResponse response,
        org.springframework.security.core.AuthenticationException error
    ) throws IOException, jakarta.servlet.ServletException {
        new BearerTokenAuthenticationEntryPoint().commence(request, response, error);
        writeProblem(request, response, HttpStatus.UNAUTHORIZED, "session.invalid");
    }

    private void forbidden(
        jakarta.servlet.http.HttpServletRequest request,
        jakarta.servlet.http.HttpServletResponse response,
        org.springframework.security.access.AccessDeniedException error
    ) throws IOException, jakarta.servlet.ServletException {
        new BearerTokenAccessDeniedHandler().handle(request, response, error);
        writeProblem(request, response, HttpStatus.FORBIDDEN, "action.forbidden");
    }

    private void writeProblem(
        jakarta.servlet.http.HttpServletRequest request,
        jakarta.servlet.http.HttpServletResponse response,
        HttpStatus status,
        String code
    ) throws IOException {
        String correlationId = request.getHeader("X-Correlation-ID");
        try {
            correlationId = UUID.fromString(correlationId).toString();
        } catch (RuntimeException invalidCorrelationId) {
            correlationId = UUID.randomUUID().toString();
        }
        response.setStatus(status.value());
        response.setHeader("X-Correlation-ID", correlationId);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), new ApiProblem(status.value(), code, Map.of(), List.of(), correlationId));
    }
}
