package com.sanchay.los.utility;

import java.math.BigDecimal;
import java.math.RoundingMode;

// indian grouping, e.g. 1,00,000.00 and 12,34,567.89 (BigDecimal only, no double)
public final class IndianCurrencyFormatter {

    public static final String RUPEE = "₹";

    private IndianCurrencyFormatter() {
    }

    public static String format(BigDecimal amount) {
        if (amount == null) {
            return "";
        }
        BigDecimal scaled = amount.setScale(2, RoundingMode.HALF_UP);
        boolean negative = scaled.signum() < 0;
        String plain = scaled.abs().toPlainString();
        int dot = plain.indexOf('.');
        String integer = plain.substring(0, dot);
        String fraction = plain.substring(dot + 1);
        return (negative ? "-" : "") + groupIndian(integer) + "." + fraction;
    }

    public static String rupees(BigDecimal amount) {
        return amount == null ? "" : RUPEE + " " + format(amount);
    }

    // INR prefix for pdf/csv since the rupee sign may not render
    public static String inr(BigDecimal amount) {
        return amount == null ? "" : "INR " + format(amount);
    }

    static String groupIndian(String digits) {
        if (digits.length() <= 3) {
            return digits;
        }
        String last3 = digits.substring(digits.length() - 3);
        String rest = digits.substring(0, digits.length() - 3);
        StringBuilder sb = new StringBuilder();
        int firstGroup = rest.length() % 2;
        if (firstGroup > 0) {
            sb.append(rest, 0, firstGroup);
        }
        for (int i = firstGroup; i < rest.length(); i += 2) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(rest, i, i + 2);
        }
        return sb.append(',').append(last3).toString();
    }

    public static String percent(BigDecimal value) {
        return value == null ? "" : value.setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
    }
}
