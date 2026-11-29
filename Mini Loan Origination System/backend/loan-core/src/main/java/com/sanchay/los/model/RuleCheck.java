package com.sanchay.los.model;

/** Outcome of one eligibility rule, with the expected and actual values used. */
public record RuleCheck(String ruleCode, String label, boolean passed, String expected, String actual, String message) {
    public RuleViolation toViolation() {
        return new RuleViolation(ruleCode, message, expected, actual);
    }
}
