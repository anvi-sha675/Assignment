package com.sanchay.los.model.exception;

import java.util.Map;

/** Something that must be unique already exists (HTTP 409). Details let the UI link to it. */
public class DuplicateResourceException extends LosException {
    public DuplicateResourceException(String code, String message) {
        super(code, message);
    }

    public DuplicateResourceException(String code, String message, Map<String, Object> details) {
        super(code, message, details, null);
    }
}
