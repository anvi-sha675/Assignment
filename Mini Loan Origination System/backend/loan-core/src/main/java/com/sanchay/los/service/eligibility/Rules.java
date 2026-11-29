package com.sanchay.los.service.eligibility;

import com.sanchay.los.model.RuleCheck;
import com.sanchay.los.service.FoirCalculator;
import com.sanchay.los.utility.IndianCurrencyFormatter;

import java.math.BigDecimal;
import java.time.Period;
import java.util.List;
import java.util.Optional;

/** The lending rules. Each is a small class; the engine runs all of them and never stops at the first failure. */
public final class Rules {

    private Rules() {
    }

    public static List<EligibilityRule> all() {
        return List.of(new AmountRangeRule(), new TenureRangeRule(), new MinimumIncomeRule(), new AgeRule(),
                new FoirRule(), new CoBorrowerRule());
    }

    private static String money(BigDecimal v) {
        return IndianCurrencyFormatter.rupees(v);
    }

    /** Requested amount within the product range (inclusive). */
    public static final class AmountRangeRule implements EligibilityRule {
        public String code() {
            return "AMOUNT_RANGE";
        }

        public Optional<RuleCheck> evaluate(EligibilityContext c) {
            BigDecimal min = c.rules().minAmount();
            BigDecimal max = c.rules().maxAmount();
            boolean ok = c.requestedAmount().compareTo(min) >= 0 && c.requestedAmount().compareTo(max) <= 0;
            String expected = money(min) + " to " + money(max);
            String msg = ok ? "Requested amount is within the " + c.rules().product() + " range"
                    : "Requested amount " + money(c.requestedAmount()) + " is outside the " + c.rules().product()
                    + " range of " + expected;
            return Optional.of(new RuleCheck(code(), "Loan amount", ok, expected, money(c.requestedAmount()), msg));
        }
    }

    /** Tenure within the product range (inclusive). */
    public static final class TenureRangeRule implements EligibilityRule {
        public String code() {
            return "TENURE_RANGE";
        }

        public Optional<RuleCheck> evaluate(EligibilityContext c) {
            int min = c.rules().minTenureMonths();
            int max = c.rules().maxTenureMonths();
            boolean ok = c.tenureMonths() >= min && c.tenureMonths() <= max;
            String expected = min + " to " + max + " months";
            String msg = ok ? "Tenure is within the allowed range"
                    : "Tenure of " + c.tenureMonths() + " months is outside the " + c.rules().product()
                    + " range of " + expected;
            return Optional.of(new RuleCheck(code(), "Tenure", ok, expected, c.tenureMonths() + " months", msg));
        }
    }

    /** Monthly net income at least the product minimum. */
    public static final class MinimumIncomeRule implements EligibilityRule {
        public String code() {
            return "MIN_INCOME";
        }

        public Optional<RuleCheck> evaluate(EligibilityContext c) {
            BigDecimal min = c.rules().minMonthlyIncome();
            boolean ok = c.monthlyIncome().compareTo(min) >= 0;
            String msg = ok ? "Monthly income meets the minimum"
                    : "Monthly income " + money(c.monthlyIncome()) + " is below the " + c.rules().product()
                    + " minimum of " + money(min);
            return Optional.of(new RuleCheck(code(), "Minimum income", ok, "at least " + money(min),
                    money(c.monthlyIncome()), msg));
        }
    }

    /** Completed age in years on the business date, inclusive range. Future date of birth always fails. */
    public static final class AgeRule implements EligibilityRule {
        public String code() {
            return "AGE_RANGE";
        }

        public Optional<RuleCheck> evaluate(EligibilityContext c) {
            if (c.dateOfBirth() == null) {
                return Optional.empty();
            }
            String expected = c.rules().minAgeYears() + " to " + c.rules().maxAgeYears() + " years";
            if (!c.dateOfBirth().isBefore(c.businessDate())) {
                return Optional.of(new RuleCheck(code(), "Applicant age", false, expected,
                        "date of birth " + c.dateOfBirth(), "Date of birth must be before the business date " + c.businessDate()));
            }
            int age = Period.between(c.dateOfBirth(), c.businessDate()).getYears();
            boolean ok = age >= c.rules().minAgeYears() && age <= c.rules().maxAgeYears();
            String msg = ok ? "Applicant age is within the allowed range"
                    : "Applicant age " + age + " years (on " + c.businessDate() + ") is outside the allowed range of " + expected;
            return Optional.of(new RuleCheck(code(), "Applicant age", ok, expected, age + " years", msg));
        }
    }

    /** FOIR at or below the limit, compared at full precision. */
    public static final class FoirRule implements EligibilityRule {
        public String code() {
            return "FOIR_LIMIT";
        }

        public Optional<RuleCheck> evaluate(EligibilityContext c) {
            BigDecimal max = c.rules().maxFoirPercent();
            boolean ok = FoirCalculator.withinLimit(c.foirPercent(), max);
            String actual = FoirCalculator.display(c.foirPercent(), max);
            String expected = "at most " + max.stripTrailingZeros().toPlainString() + "%";
            String msg = ok ? "FOIR is within the limit"
                    : "FOIR " + actual + " exceeds the maximum of " + max.stripTrailingZeros().toPlainString()
                    + "% (obligations " + money(c.existingObligations()) + " + EMI " + money(c.emi())
                    + " on income " + money(c.monthlyIncome()) + ")";
            return Optional.of(new RuleCheck(code(), "FOIR", ok, expected, actual, msg));
        }
    }

    /** EDUCATION loans may not have a co-borrower. */
    public static final class CoBorrowerRule implements EligibilityRule {
        public String code() {
            return "CO_BORROWER";
        }

        public Optional<RuleCheck> evaluate(EligibilityContext c) {
            boolean allowed = c.rules().coBorrowerAllowed();
            boolean ok = allowed || !c.hasCoBorrower();
            String expected = allowed ? "allowed" : "not allowed";
            String msg = ok ? "Co-borrower rule satisfied" : "Co-borrower not allowed for " + c.rules().product();
            return Optional.of(new RuleCheck(code(), "Co-borrower", ok, expected,
                    c.hasCoBorrower() ? "co-borrower present" : "none", msg));
        }
    }
}
