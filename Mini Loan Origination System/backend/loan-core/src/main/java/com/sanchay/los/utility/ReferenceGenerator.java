package com.sanchay.los.utility;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/** Disbursement reference: DSB-{yyyyMMdd}-{BRANCH}-{6 random base32 chars}, e.g. DSB-20261126-BR001-K7QX2M. */
public final class ReferenceGenerator {
    private static final char[] BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final SecureRandom RANDOM = new SecureRandom();

    private ReferenceGenerator() {
    }

    public static String disbursementReference(LocalDate businessDate, String branchCode) {
        StringBuilder sb = new StringBuilder("DSB-").append(businessDate.format(DAY)).append('-')
                .append(branchCode).append('-');
        for (int i = 0; i < 6; i++) {
            sb.append(BASE32[RANDOM.nextInt(BASE32.length)]);
        }
        return sb.toString();
    }

    public static boolean isValidFormat(String reference) {
        return reference != null && reference.matches("^[A-Z0-9][A-Z0-9-]{5,39}$");
    }
}
