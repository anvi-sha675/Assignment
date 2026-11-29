package com.sanchay.los.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One version of the lending rules of a product (row of product_config). Immutable. A copy of the
 * version used is snapshotted onto every submitted application.
 */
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
