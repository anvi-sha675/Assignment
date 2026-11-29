package com.sanchay.los.model.exception;

import java.util.Map;

/** A well-formed request that a business rule forbids (HTTP 422). */
public class BusinessRuleException extends LosException {
    public BusinessRuleException(String code, String message) {
        super(code, message);
    }

    public BusinessRuleException(String code, String message, Map<String, Object> details) {
        super(code, message, details, null);
    }
}
