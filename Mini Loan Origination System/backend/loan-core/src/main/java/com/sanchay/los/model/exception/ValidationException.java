package com.sanchay.los.model.exception;

import java.util.LinkedHashMap;
import java.util.Map;

/** Invalid input. Carries field-level errors so the UI can show them inline (HTTP 400). */
public class ValidationException extends LosException {
    private final Map<String, String> fieldErrors;

    public ValidationException(String message) {
        this(message, Map.of());
    }

    public ValidationException(String message, Map<String, String> fieldErrors) {
        super("VALIDATION_FAILED", message);
        this.fieldErrors = Map.copyOf(new LinkedHashMap<>(fieldErrors));
    }

    public static ValidationException field(String field, String message) {
        return new ValidationException(message, Map.of(field, message));
    }

    public Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
