package com.sanchay.los.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result of an eligibility assessment. foirPercent keeps full precision (scale at least 6).
 * It is the value compared with the threshold. Display uses 2 dp.
 */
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
