package com.sanchay.los.model;

/** A failed rule as stored in loan_application.eligibility_reasons (JSON array). */
public record RuleViolation(String ruleCode, String message, String expected, String actual) {
}
