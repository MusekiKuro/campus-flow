package com.campusflow.shared;

import java.util.Map;
import org.springframework.http.HttpStatus;

public final class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Map<String, String> parameters;

    public ApiException(HttpStatus status, String code) {
        this(status, code, Map.of());
    }

    public ApiException(HttpStatus status, String code, Map<String, String> parameters) {
        super(code);
        this.status = status;
        this.code = code;
        this.parameters = Map.copyOf(parameters);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Map<String, String> parameters() {
        return parameters;
    }

    public static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "resource.notFound");
    }

    public static ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "action.forbidden");
    }

    public static ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "session.invalid");
    }

    public static ApiException conflict(String code) {
        return new ApiException(HttpStatus.CONFLICT, code);
    }
}
