package com.sanchay.los.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

// FOIR = (obligations + emi) / income * 100
// compared at full precision so 50.00003% still fails a 50% limit
public final class FoirCalculator {
    public static final int COMPARISON_SCALE = 10;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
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

    public static boolean withinLimit(BigDecimal foirPercent, BigDecimal maxFoirPercent) {
        return foirPercent.compareTo(maxFoirPercent) <= 0;
    }

    public static BigDecimal forStorage(BigDecimal foirPercent) {
        BigDecimal v = foirPercent.setScale(4, RoundingMode.HALF_UP);
        return v.compareTo(STORAGE_MAX) > 0 ? STORAGE_MAX : v;
    }

    // shows more decimals when 2 would hide why it passed/failed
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
