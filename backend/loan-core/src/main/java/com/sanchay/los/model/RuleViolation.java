package com.sanchay.los.model;

public record RuleViolation(String ruleCode, String message, String expected, String actual) {
}
