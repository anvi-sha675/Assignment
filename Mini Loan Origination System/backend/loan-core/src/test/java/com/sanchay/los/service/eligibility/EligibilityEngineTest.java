package com.sanchay.los.service.eligibility;

import com.sanchay.los.model.EligibilityResult;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.ProductRules;
import com.sanchay.los.model.RuleCheck;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Rule boundaries (scenarios 1, 2, 5 and the EDUCATION co-borrower rule) without a database. */
class EligibilityEngineTest {
    static final LocalDate BD = LocalDate.of(2026, 11, 26);
    static final LocalDate DOB_30 = LocalDate.of(1996, 1, 1);
    final EligibilityEngine engine = new EligibilityEngine();

    static ProductRules personal() {
        return new ProductRules(Product.PERSONAL, 1, new BigDecimal("50000.00"), new BigDecimal("500000.00"), 12, 60,
                new BigDecimal("20000.00"), new BigDecimal("12.000"), new BigDecimal("50.0000"), true, 21, 60,
                LocalDateTime.of(2000, 1, 1, 0, 0), "SYSTEM", LocalDateTime.of(2026, 1, 1, 0, 0), "test");
    }

    static ProductRules education() {
        return new ProductRules(Product.EDUCATION, 1, new BigDecimal("100000.00"), new BigDecimal("1000000.00"), 12, 84,
                new BigDecimal("15000.00"), new BigDecimal("10.000"), new BigDecimal("50.0000"), false, 21, 60,
                LocalDateTime.of(2000, 1, 1, 0, 0), "SYSTEM", LocalDateTime.of(2026, 1, 1, 0, 0), "test");
    }

    private RuleCheck check(EligibilityResult r, String code) {
        return r.checks().stream().filter(c -> c.ruleCode().equals(code)).findFirst().orElseThrow();
    }

    private EligibilityResult personal(String amount, int tenure, String income) {
        return engine.evaluate(personal(), new BigDecimal(amount), tenure, new BigDecimal(income), BigDecimal.ZERO, false, DOB_30, BD);
    }

    @ParameterizedTest(name = "PERSONAL amount {0} -> {1}")
    @CsvSource({"49999.99,false", "50000,true", "500000,true", "500000.01,false"})
    void personalAmountBoundaries(String amount, boolean pass) {
        assertThat(check(personal(amount, 60, "1000000"), "AMOUNT_RANGE").passed()).isEqualTo(pass);
    }

    @ParameterizedTest(name = "PERSONAL tenure {0} -> {1}")
    @CsvSource({"11,false", "12,true", "60,true", "61,false"})
    void personalTenureBoundaries(int tenure, boolean pass) {
        assertThat(check(personal("100000", tenure, "1000000"), "TENURE_RANGE").passed()).isEqualTo(pass);
    }

    @ParameterizedTest(name = "EDUCATION amount {0} -> {1}")
    @CsvSource({"99999.99,false", "100000,true", "1000000,true", "1000000.01,false"})
    void educationAmountBoundaries(String amount, boolean pass) {
        EligibilityResult r = engine.evaluate(education(), new BigDecimal(amount), 84, new BigDecimal("1000000"),
                BigDecimal.ZERO, false, DOB_30, BD);
        assertThat(check(r, "AMOUNT_RANGE").passed()).isEqualTo(pass);
    }

    @ParameterizedTest(name = "EDUCATION tenure {0} -> {1}")
    @CsvSource({"11,false", "12,true", "84,true", "85,false"})
    void educationTenureBoundaries(int tenure, boolean pass) {
        EligibilityResult r = engine.evaluate(education(), new BigDecimal("200000"), tenure, new BigDecimal("1000000"),
                BigDecimal.ZERO, false, DOB_30, BD);
        assertThat(check(r, "TENURE_RANGE").passed()).isEqualTo(pass);
    }

    @ParameterizedTest(name = "{0} income {1} -> {2}")
    @CsvSource({"EDUCATION,14999.99,false", "EDUCATION,15000,true", "PERSONAL,19999.99,false", "PERSONAL,20000,true"})
    void minimumIncome(Product product, String income, boolean pass) {
        ProductRules rules = product == Product.PERSONAL ? personal() : education();
        EligibilityResult r = engine.evaluate(rules, new BigDecimal("100000"), 12, new BigDecimal(income),
                BigDecimal.ZERO, false, DOB_30, BD);
        assertThat(check(r, "MIN_INCOME").passed()).isEqualTo(pass);
    }

    @ParameterizedTest(name = "DOB {0} on 2026-11-26 -> age ok {1}")
    @CsvSource({
            "2005-11-27,false",   // turns 21 tomorrow: age 20
            "2005-11-26,true",    // 21st birthday today
            "2005-11-25,true",
            "1966-11-27,true",    // 60, turns 61 tomorrow
            "1965-11-26,false",   // 61st birthday today
            "1965-11-27,true",    // 60 until tomorrow
            "2026-11-27,false",   // future date of birth
            "2026-11-26,false"    // born today
    })
    void ageBoundaries(String dob, boolean pass) {
        EligibilityResult r = engine.evaluate(personal(), new BigDecimal("100000"), 12, new BigDecimal("100000"),
                BigDecimal.ZERO, false, LocalDate.parse(dob), BD);
        assertThat(check(r, "AGE_RANGE").passed()).isEqualTo(pass);
    }

    @Test
    void leapYearBirthday() {
        // born 29 Feb 2004: Period.between counts 28 Feb 2025 as not yet 21 and 1 Mar 2025 as 21
        LocalDate dob = LocalDate.of(2004, 2, 29);
        EligibilityResult before = engine.evaluate(personal(), new BigDecimal("100000"), 12, new BigDecimal("100000"),
                BigDecimal.ZERO, false, dob, LocalDate.of(2025, 2, 28));
        EligibilityResult after = engine.evaluate(personal(), new BigDecimal("100000"), 12, new BigDecimal("100000"),
                BigDecimal.ZERO, false, dob, LocalDate.of(2025, 3, 1));
        assertThat(check(before, "AGE_RANGE").passed()).isFalse();
        assertThat(check(after, "AGE_RANGE").passed()).isTrue();
    }

    @Test
    void educationWithCoBorrowerIsIneligible() {
        EligibilityResult r = engine.evaluate(education(), new BigDecimal("300000"), 60, new BigDecimal("50000"),
                BigDecimal.ZERO, true, DOB_30, BD);
        assertThat(r.eligible()).isFalse();
        assertThat(check(r, "CO_BORROWER").message()).isEqualTo("Co-borrower not allowed for EDUCATION");
    }

    @Test
    void personalWithCoBorrowerIsAllowed() {
        EligibilityResult r = engine.evaluate(personal(), new BigDecimal("100000"), 12, new BigDecimal("50000"),
                BigDecimal.ZERO, true, DOB_30, BD);
        assertThat(check(r, "CO_BORROWER").passed()).isTrue();
    }

    @Test
    void collectsEveryFailureNotJustTheFirst() {
        EligibilityResult r = engine.evaluate(education(), new BigDecimal("50000"), 90, new BigDecimal("10000"),
                new BigDecimal("9000"), true, LocalDate.of(2010, 1, 1), BD);
        assertThat(r.violations()).extracting("ruleCode").containsExactly("AMOUNT_RANGE", "TENURE_RANGE", "MIN_INCOME",
                "AGE_RANGE", "FOIR_LIMIT", "CO_BORROWER");
        assertThat(r.violations()).allSatisfy(v -> {
            assertThat(v.expected()).isNotBlank();
            assertThat(v.actual()).isNotBlank();
        });
    }

    @Test
    void ageRuleSkippedWithoutDateOfBirth() {
        EligibilityResult r = engine.evaluate(personal(), new BigDecimal("100000"), 12, new BigDecimal("30000"),
                new BigDecimal("5000"), false, null, BD);
        assertThat(r.checks()).extracting("ruleCode").doesNotContain("AGE_RANGE");
        assertThat(r.emi()).isEqualByComparingTo("8884.88");
        assertThat(r.eligible()).isTrue();
    }
}
