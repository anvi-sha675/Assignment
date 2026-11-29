package com.sanchay.los.service.eligibility;

import com.sanchay.los.model.ProductRules;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Everything a rule needs to decide. EMI and FOIR are computed once by the engine.
 * {@code dateOfBirth} may be null in the calculator preview when no customer is chosen yet; the age rule is then skipped.
 */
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
