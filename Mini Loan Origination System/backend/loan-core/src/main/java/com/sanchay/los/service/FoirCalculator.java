package com.sanchay.los.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * FOIR (Fixed Obligations to Income Ratio) = (existing monthly obligations + ROUNDED EMI) / monthly net income x 100.
 * <p>
 * The result keeps 10 decimal places and is compared with the threshold at that precision, so
 * 50.0000333% FAILS a 50% limit. (Rounding to 2 dp before comparing would wrongly pass it.)
 * Display uses 2 dp; storage uses DECIMAL(9,4).
 */
public final class FoirCalculator {
    public static final int COMPARISON_SCALE = 10;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** Largest value DECIMAL(9,4) can hold. */
    public static final BigDecimal STORAGE_MAX = new BigDecimal("99999.9999");

    private FoirCalculator() {
    }

    public static BigDecimal foirPercent(BigDecimal existingObligations, BigDecimal roundedEmi, BigDecimal monthlyIncome) {
        if (monthlyIncome == null || monthlyIncome.signum() <= 0) {
            throw new IllegalArgumentException("Monthly income must be greater than zero");
        }
        if (existingObligations == null || existingObligations.signum() < 0) {
            throw new IllegalArgumentException("Existing obligations cannot be negative");
        }
        return existingObligations.add(roundedEmi).multiply(HUNDRED)
                .divide(monthlyIncome, COMPARISON_SCALE, RoundingMode.HALF_UP);
    }

    /** True when FOIR is within the limit, compared at full precision (inclusive). */
    public static boolean withinLimit(BigDecimal foirPercent, BigDecimal maxFoirPercent) {
        return foirPercent.compareTo(maxFoirPercent) <= 0;
    }

    /** Value written to loan_application.foir_percentage (DECIMAL(9,4)). */
    public static BigDecimal forStorage(BigDecimal foirPercent) {
        BigDecimal v = foirPercent.setScale(4, RoundingMode.HALF_UP);
        return v.compareTo(STORAGE_MAX) > 0 ? STORAGE_MAX : v;
    }

    /**
     * Human-readable FOIR. Normally 2 dp; when 2 dp would hide why the limit check passed or failed
     * (e.g. 50.0000333% shown as 50.00%), it shows up to 7 dp.
     */
    public static String display(BigDecimal foirPercent, BigDecimal maxFoirPercent) {
        BigDecimal two = foirPercent.setScale(2, RoundingMode.HALF_UP);
        boolean passes = withinLimit(foirPercent, maxFoirPercent);
        boolean twoDpPasses = withinLimit(two, maxFoirPercent);
        if (maxFoirPercent != null && passes != twoDpPasses) {
            return foirPercent.setScale(7, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
        }
        return two.toPlainString() + "%";
    }
}
