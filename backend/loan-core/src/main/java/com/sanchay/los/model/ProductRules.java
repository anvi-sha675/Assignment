package com.sanchay.los.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// one version of a product's rules, copied onto each submitted application
public record ProductRules(
        Product product,
        int versionNo,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        int minTenureMonths,
        int maxTenureMonths,
        BigDecimal minMonthlyIncome,
        BigDecimal annualInterestRate,
        BigDecimal maxFoirPercent,
        boolean coBorrowerAllowed,
        int minAgeYears,
        int maxAgeYears,
        LocalDateTime effectiveFrom,
        String changedBy,
        LocalDateTime changedAt,
        String changeReason) {
}
