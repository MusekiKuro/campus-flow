package com.campusflow.config;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.webmvc.autoconfigure.WebMvcRegistrations;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;

@Configuration(proxyBeanMethods = false)
public class CredentialRequestLoggingConfiguration {

    @Bean
    WebMvcRegistrations credentialSafeWebMvcRegistrations() {
        return new WebMvcRegistrations() {
            @Override
            public ExceptionHandlerExceptionResolver getExceptionHandlerExceptionResolver() {
                return new CredentialSafeExceptionHandlerExceptionResolver();
            }
        };
    }

    private static final class CredentialSafeExceptionHandlerExceptionResolver extends ExceptionHandlerExceptionResolver {

        private static final Set<String> CREDENTIAL_ROUTES = Set.of("/api/auth/register", "/api/auth/login", "/api/admin/users");

        @Override
        protected String buildLogMessage(Exception exception, HttpServletRequest request) {
            Object bestMatchingPattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            if ("POST".equals(request.getMethod()) && bestMatchingPattern instanceof String route && CREDENTIAL_ROUTES.contains(route)) {
                return exception.getClass().getName() + " [credential request details redacted]";
            }
            return super.buildLogMessage(exception, request);
        }
    }
}
