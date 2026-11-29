package com.sanchay.los.model.input;

import com.sanchay.los.model.Product;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Live EMI / FOIR preview. Nothing is persisted. customerId or dateOfBirth enables the age rule. */
public record CalculatorInput(
        Product product,
        BigDecimal requestedAmount,
        Integer tenureMonths,
        BigDecimal monthlyIncome,
        BigDecimal existingMonthlyObligations,
        Boolean hasCoBorrower,
        Long customerId,
        LocalDate dateOfBirth) {
}
