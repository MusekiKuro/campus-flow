package com.campusflow.shared;

import java.util.List;
import java.util.Map;

/** Stable, localizable error contract for CampusFlow operations. */
public record ApiProblem(int status, String code, Map<String, String> parameters, List<FieldError> fieldErrors, String correlationId) {
    public record FieldError(String field, String code) {}
}
