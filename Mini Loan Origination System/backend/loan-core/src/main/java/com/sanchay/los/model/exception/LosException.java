package com.sanchay.los.model.exception;

import java.util.Map;

/** Base type for every domain error. {@code code} is stable and is sent to clients. */
public abstract class LosException extends RuntimeException {
    private final String code;
    private final Map<String, Object> details;

    protected LosException(String code, String message) {
        this(code, message, Map.of(), null);
    }

    protected LosException(String code, String message, Map<String, Object> details, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    public String code() {
        return code;
    }

    /** Structured, client-safe extra data (never contains full KYC values). */
    public Map<String, Object> details() {
        return details;
    }
}
