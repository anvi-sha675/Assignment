package com.sanchay.los.model;

public record RuleCheck(String ruleCode, String label, boolean passed, String expected, String actual, String message) {
    public RuleViolation toViolation() {
        return new RuleViolation(ruleCode, message, expected, actual);
    }
}
