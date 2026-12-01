package com.campusflow.shared;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** One safe error shape for the CampusFlow feature controllers. */
@RestControllerAdvice(
    basePackages = {
        "com.campusflow.account",
        "com.campusflow.team",
        "com.campusflow.project",
        "com.campusflow.task",
        "com.campusflow.milestone",
        "com.campusflow.discussion",
        "com.campusflow.attachment",
        "com.campusflow.notification",
        "com.campusflow.dashboard",
        "com.campusflow.analytics",
        "com.campusflow.assistant",
        "com.campusflow.calendar",
        "com.campusflow.showcase",
    }
)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiProblemAdvice {

    private static final Logger log = LoggerFactory.getLogger(ApiProblemAdvice.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiProblem> domainError(ApiException error, HttpServletRequest request) {
        return response(error.status(), error.code(), error.parameters(), List.of(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiProblem> invalidFields(MethodArgumentNotValidException error, HttpServletRequest request) {
        var fields = error
            .getBindingResult()
            .getFieldErrors()
            .stream()
            .map(field -> new ApiProblem.FieldError(field.getField(), field.getCode() == null ? "invalid" : field.getCode()))
            .toList();
        return response(HttpStatus.BAD_REQUEST, "request.validation", Map.of(), fields, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiProblem> invalidBody(HttpMessageNotReadableException error, HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST, "request.invalid", Map.of(), List.of(), request);
    }

    @ExceptionHandler({ MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class })
    public ResponseEntity<ApiProblem> invalidRequest(Exception error, HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST, "request.invalid", Map.of(), List.of(), request);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiProblem> methodValidation(HandlerMethodValidationException error, HttpServletRequest request) {
        if (error.isForReturnValue()) return unexpected(error, request);
        List<ApiProblem.FieldError> fields = new ArrayList<>();
        error.getParameterValidationResults().forEach(result -> {
            if (result instanceof ParameterErrors parameterErrors && parameterErrors.hasFieldErrors()) {
                parameterErrors
                    .getFieldErrors()
                    .forEach(field ->
                        fields.add(new ApiProblem.FieldError(field.getField(), field.getCode() == null ? "invalid" : field.getCode()))
                    );
                return;
            }
            String name = result.getMethodParameter().getParameterName();
            fields.add(new ApiProblem.FieldError(name == null ? "parameter" : name, "invalid"));
        });
        if (!error.getCrossParameterValidationResults().isEmpty()) fields.add(new ApiProblem.FieldError("request", "invalid"));
        return response(HttpStatus.BAD_REQUEST, "request.validation", Map.of(), fields, request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiProblem> accessDenied(AccessDeniedException error, HttpServletRequest request) {
        return response(HttpStatus.FORBIDDEN, "action.forbidden", Map.of(), List.of(), request);
    }

    @ExceptionHandler({ DataIntegrityViolationException.class, ObjectOptimisticLockingFailureException.class })
    public ResponseEntity<ApiProblem> conflict(Exception error, HttpServletRequest request) {
        return response(HttpStatus.CONFLICT, "state.conflict", Map.of(), List.of(), request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiProblem> unexpected(Exception error, HttpServletRequest request) {
        String id = correlationId(request);
        log.error("Unhandled CampusFlow API error [{}]", id, error);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "internal.error", Map.of(), List.of(), id);
    }

    ResponseEntity<ApiProblem> protocolError(HttpStatus status, String code, HttpServletRequest request) {
        return response(status, code, Map.of(), List.of(), request);
    }

    private ResponseEntity<ApiProblem> response(
        HttpStatus status,
        String code,
        Map<String, String> parameters,
        List<ApiProblem.FieldError> fieldErrors,
        HttpServletRequest request
    ) {
        return response(status, code, parameters, fieldErrors, correlationId(request));
    }

    private ResponseEntity<ApiProblem> response(
        HttpStatus status,
        String code,
        Map<String, String> parameters,
        List<ApiProblem.FieldError> fieldErrors,
        String correlationId
    ) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Correlation-ID", correlationId);
        return new ResponseEntity<>(new ApiProblem(status.value(), code, parameters, fieldErrors, correlationId), headers, status);
    }

    private String correlationId(HttpServletRequest request) {
        String value = request.getHeader("X-Correlation-ID");
        if (value != null) {
            try {
                return UUID.fromString(value).toString();
            } catch (IllegalArgumentException ignored) {
                /* Invalid client-provided ids are replaced. */
            }
        }
        return UUID.randomUUID().toString();
    }
}
