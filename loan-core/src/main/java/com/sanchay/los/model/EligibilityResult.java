package com.sanchay.los.model;

import java.math.BigDecimal;
import java.util.List;

// foirPercent keeps full precision for the check, only shown with 2 decimals
public record EligibilityResult(
        BigDecimal annualInterestRate,
        BigDecimal emi,
        BigDecimal foirPercent,
        boolean eligible,
        List<RuleCheck> checks) {

    public EligibilityResult {
        checks = List.copyOf(checks);
    }

    public List<RuleViolation> violations() {
        return checks.stream().filter(c -> !c.passed()).map(RuleCheck::toViolation).toList();
    }
}
