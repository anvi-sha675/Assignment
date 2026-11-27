package com.sanchay.los.service.eligibility;

import com.sanchay.los.model.ProductRules;

import java.math.BigDecimal;
import java.time.LocalDate;

// dateOfBirth can be null in preview, then age rule is skipped
public record EligibilityContext(
        ProductRules rules,
        BigDecimal requestedAmount,
        int tenureMonths,
        BigDecimal monthlyIncome,
        BigDecimal existingObligations,
        boolean hasCoBorrower,
        LocalDate dateOfBirth,
        LocalDate businessDate,
        BigDecimal emi,
        BigDecimal foirPercent) {
}
