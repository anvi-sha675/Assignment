package com.sanchay.los.model.input;

import com.sanchay.los.model.Product;

import java.math.BigDecimal;

public record ApplicationInput(
        Long customerId,
        Product product,
        String branchCode,
        BigDecimal requestedAmount,
        Integer tenureMonths,
        BigDecimal monthlyIncome,
        BigDecimal existingMonthlyObligations,
        String coBorrowerName,
        String coBorrowerRelation) {
}
