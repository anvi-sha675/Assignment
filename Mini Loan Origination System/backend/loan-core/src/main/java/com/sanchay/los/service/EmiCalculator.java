package com.sanchay.los.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * EMI = P x r x (1+r)^n / ((1+r)^n - 1), with r = annual rate / 12 / 100 and n = tenure in months.
 * Intermediates use DECIMAL128 (34 significant digits, HALF_EVEN). The EMI is rounded to 2 dp HALF_UP.
 * When r = 0 the EMI is simply P / n.
 * Worked example: 1,00,000 at 12% for 12 months gives 8,884.88.
 */
public final class EmiCalculator {
    public static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal TWELVE_HUNDRED = BigDecimal.valueOf(1200);

    private EmiCalculator() {
    }

    public static BigDecimal monthlyRate(BigDecimal annualRatePercent) {
        return annualRatePercent.divide(TWELVE_HUNDRED, MC);
    }

    public static BigDecimal emi(BigDecimal principal, BigDecimal annualRatePercent, int months) {
        if (principal == null || principal.signum() <= 0) {
            throw new IllegalArgumentException("Principal must be greater than zero");
        }
        if (months <= 0) {
            throw new IllegalArgumentException("Tenure must be at least one month");
        }
        if (annualRatePercent == null || annualRatePercent.signum() < 0) {
            throw new IllegalArgumentException("Interest rate cannot be negative");
        }
        if (annualRatePercent.signum() == 0) {
            return principal.divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP);
        }
        BigDecimal r = monthlyRate(annualRatePercent);
        BigDecimal growth = BigDecimal.ONE.add(r, MC).pow(months, MC);
        BigDecimal numerator = principal.multiply(r, MC).multiply(growth, MC);
        BigDecimal denominator = growth.subtract(BigDecimal.ONE, MC);
        return numerator.divide(denominator, MC).setScale(2, RoundingMode.HALF_UP);
    }

    /** One row of the amortization schedule. */
    public record Installment(int month, BigDecimal opening, BigDecimal emi, BigDecimal interest,
                              BigDecimal principal, BigDecimal closing) {
    }

    public record Schedule(BigDecimal emi, List<Installment> rows, BigDecimal totalInterest, BigDecimal totalPayable) {
        public Schedule {
            rows = List.copyOf(rows);
        }
    }

    /**
     * Amortization schedule (display only). Monthly interest is rounded to 2 dp; the final instalment
     * absorbs the rounding residue so the closing balance is exactly zero.
     */
    public static Schedule schedule(BigDecimal principal, BigDecimal annualRatePercent, int months) {
        BigDecimal emi = emi(principal, annualRatePercent, months);
        BigDecimal r = monthlyRate(annualRatePercent);
        BigDecimal balance = principal.setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalInterest = BigDecimal.ZERO;
        BigDecimal totalPaid = BigDecimal.ZERO;
        List<Installment> rows = new ArrayList<>(months);
        for (int m = 1; m <= months; m++) {
            BigDecimal interest = balance.multiply(r, MC).setScale(2, RoundingMode.HALF_UP);
            BigDecimal payment = emi;
            BigDecimal principalPart = payment.subtract(interest);
            if (m == months || principalPart.compareTo(balance) > 0) {
                principalPart = balance;
                payment = principalPart.add(interest);
            }
            BigDecimal closing = balance.subtract(principalPart);
            rows.add(new Installment(m, balance, payment, interest, principalPart, closing));
            totalInterest = totalInterest.add(interest);
            totalPaid = totalPaid.add(payment);
            balance = closing;
        }
        return new Schedule(emi, rows, totalInterest, totalPaid);
    }
}
