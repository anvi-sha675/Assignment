package com.sanchay.los.service.eligibility;

import com.sanchay.los.model.EligibilityResult;
import com.sanchay.los.model.ProductRules;
import com.sanchay.los.model.RuleCheck;
import com.sanchay.los.service.EmiCalculator;
import com.sanchay.los.service.FoirCalculator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the full rule chain and collects every result (pass and fail), so the UI and console can show
 * all failed rules at once with actual vs expected values. Used by submission and the live calculator.
 */
public final class EligibilityEngine {
    private final List<EligibilityRule> rules;

    public EligibilityEngine() {
        this(Rules.all());
    }

    public EligibilityEngine(List<EligibilityRule> rules) {
        this.rules = List.copyOf(rules);
    }

    public EligibilityResult evaluate(ProductRules productRules, BigDecimal requestedAmount, int tenureMonths,
                                      BigDecimal monthlyIncome, BigDecimal existingObligations, boolean hasCoBorrower,
                                      LocalDate dateOfBirth, LocalDate businessDate) {
        BigDecimal emi = EmiCalculator.emi(requestedAmount, productRules.annualInterestRate(), tenureMonths);
        BigDecimal foir = FoirCalculator.foirPercent(existingObligations, emi, monthlyIncome);
        EligibilityContext ctx = new EligibilityContext(productRules, requestedAmount, tenureMonths, monthlyIncome,
                existingObligations, hasCoBorrower, dateOfBirth, businessDate, emi, foir);
        List<RuleCheck> checks = new ArrayList<>();
        for (EligibilityRule rule : rules) {
            rule.evaluate(ctx).ifPresent(checks::add);
        }
        boolean eligible = checks.stream().allMatch(RuleCheck::passed);
        return new EligibilityResult(productRules.annualInterestRate(), emi, foir, eligible, checks);
    }
}
