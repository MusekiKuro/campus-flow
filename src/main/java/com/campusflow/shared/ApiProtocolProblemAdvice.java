package com.campusflow.shared;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Handles method mismatch before Spring has selected a feature controller. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiProtocolProblemAdvice {

    private final ApiProblemAdvice problems;

    public ApiProtocolProblemAdvice(ApiProblemAdvice problems) {
        this.problems = problems;
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiProblem> methodNotAllowed(HttpRequestMethodNotSupportedException error, HttpServletRequest request) {
        ResponseEntity<ApiProblem> body = problems.protocolError(HttpStatus.METHOD_NOT_ALLOWED, "request.methodNotAllowed", request);
        HttpHeaders headers = new HttpHeaders();
        headers.addAll(body.getHeaders());
        String[] methods = error.getSupportedMethods();
        if (methods != null) headers.setAllow(
            Arrays.stream(methods).map(org.springframework.http.HttpMethod::valueOf).collect(Collectors.toCollection(LinkedHashSet::new))
        );
        return new ResponseEntity<>(body.getBody(), headers, HttpStatus.METHOD_NOT_ALLOWED);
    }
}
