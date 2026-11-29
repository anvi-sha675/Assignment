package com.sanchay.los.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Worked example from the brief, reproduced exactly (scenarios 4 and 5). */
class EmiFoirCalculatorTest {
    private static final BigDecimal LIMIT = new BigDecimal("50.0000");

    @Test
    void workedExampleEmi() {
        assertThat(EmiCalculator.emi(new BigDecimal("100000"), new BigDecimal("12"), 12)).isEqualByComparingTo("8884.88");
    }

    @Test
    void zeroRateIsPrincipalOverTenure() {
        assertThat(EmiCalculator.emi(new BigDecimal("120000"), BigDecimal.ZERO, 12)).isEqualByComparingTo("10000.00");
        assertThat(EmiCalculator.emi(new BigDecimal("100000"), BigDecimal.ZERO, 7)).isEqualByComparingTo("14285.71");
    }

    @Test
    void largeTenureAndAmount() {
        assertThat(EmiCalculator.emi(new BigDecimal("1000000"), new BigDecimal("10"), 84)).isEqualByComparingTo("16601.18");
        assertThat(EmiCalculator.emi(new BigDecimal("500000"), new BigDecimal("12"), 60)).isEqualByComparingTo("11122.22");
        assertThat(EmiCalculator.emi(new BigDecimal("50000"), new BigDecimal("12"), 600)).isEqualByComparingTo("501.28");
    }

    @Test
    void rejectsInvalidInputs() {
        assertThatThrownBy(() -> EmiCalculator.emi(BigDecimal.ZERO, BigDecimal.TEN, 12)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmiCalculator.emi(BigDecimal.TEN, BigDecimal.TEN, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmiCalculator.emi(BigDecimal.TEN, new BigDecimal("-1"), 12)).isInstanceOf(IllegalArgumentException.class);
    }

    private static BigDecimal foir(String obligations) {
        BigDecimal emi = EmiCalculator.emi(new BigDecimal("100000"), new BigDecimal("12"), 12);
        return FoirCalculator.foirPercent(new BigDecimal(obligations), emi, new BigDecimal("30000"));
    }

    @Test
    void foirPassesAt46_28() {
        BigDecimal f = foir("5000");
        assertThat(FoirCalculator.display(f, LIMIT)).isEqualTo("46.28%");
        assertThat(FoirCalculator.withinLimit(f, LIMIT)).isTrue();
    }

    @Test
    void foirFailsAt52_95() {
        BigDecimal f = foir("7000");
        assertThat(FoirCalculator.display(f, LIMIT)).isEqualTo("52.95%");
        assertThat(FoirCalculator.withinLimit(f, LIMIT)).isFalse();
    }

    @Test
    void foirExactlyFiftyPasses() {
        BigDecimal f = foir("6115.12");
        assertThat(f).isEqualByComparingTo("50");
        assertThat(FoirCalculator.withinLimit(f, LIMIT)).isTrue();
        assertThat(FoirCalculator.display(f, LIMIT)).isEqualTo("50.00%");
    }

    @Test
    void foirJustAboveFiftyFailsAtFullPrecision() {
        BigDecimal f = foir("6115.13");
        assertThat(f.toPlainString()).startsWith("50.0000333");
        assertThat(FoirCalculator.withinLimit(f, LIMIT)).isFalse();
        // rounding to 2 dp first would wrongly pass this case; the display shows enough digits to explain the failure
        assertThat(FoirCalculator.withinLimit(f.setScale(2, java.math.RoundingMode.HALF_UP), LIMIT)).isTrue();
        assertThat(FoirCalculator.display(f, LIMIT)).isEqualTo("50.0000333%");
        assertThat(FoirCalculator.forStorage(f)).isEqualByComparingTo("50.0000");
    }

    @Test
    void foirFiftyPointZeroOneFails() {
        BigDecimal f = foir("6118.12");
        assertThat(FoirCalculator.display(f, LIMIT)).isEqualTo("50.01%");
        assertThat(FoirCalculator.withinLimit(f, LIMIT)).isFalse();
    }

    @Test
    void foirStorageIsCapped() {
        BigDecimal f = FoirCalculator.foirPercent(new BigDecimal("10000000"), new BigDecimal("1"), new BigDecimal("1"));
        assertThat(FoirCalculator.forStorage(f)).isEqualByComparingTo(FoirCalculator.STORAGE_MAX);
    }

    @Test
    void amortizationScheduleClosesAtZero() {
        EmiCalculator.Schedule s = EmiCalculator.schedule(new BigDecimal("100000"), new BigDecimal("12"), 12);
        assertThat(s.rows()).hasSize(12);
        assertThat(s.rows().get(0).interest()).isEqualByComparingTo("1000.00");
        assertThat(s.rows().get(11).closing()).isEqualByComparingTo("0");
        assertThat(s.totalPayable().subtract(s.totalInterest())).isEqualByComparingTo("100000.00");
        assertThat(s.totalInterest()).isEqualByComparingTo("6618.53");
    }
}
