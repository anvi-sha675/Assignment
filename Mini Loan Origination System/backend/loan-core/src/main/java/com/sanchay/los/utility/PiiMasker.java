package com.sanchay.los.utility;

/** Masks personal identifiers for lists, logs, CSV files and NG_CORE_BANKING. */
public final class PiiMasker {

    private PiiMasker() {
    }

    /** 9876543210 -> 98XXXXXX10 */
    public static String mobile(String mobile) {
        if (mobile == null || mobile.length() < 4) {
            return mobile == null ? "" : "XXXX";
        }
        return mobile.substring(0, 2) + "X".repeat(mobile.length() - 4) + mobile.substring(mobile.length() - 2);
    }

    /** ABCDE1234F -> XXXXXX234F */
    public static String pan(String pan) {
        if (pan == null || pan.isBlank()) {
            return "";
        }
        return "X".repeat(Math.max(0, pan.length() - 4)) + pan.substring(Math.max(0, pan.length() - 4));
    }

    /** last4 1234 -> XXXX XXXX 1234 */
    public static String aadhaarFromLast4(String last4) {
        if (last4 == null || last4.isBlank()) {
            return "";
        }
        return "XXXX XXXX " + last4;
    }

    /** Email a.sharma@example.com -> a*******@example.com */
    public static String email(String email) {
        if (email == null || email.isBlank()) {
            return "";
        }
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***" + (at >= 0 ? email.substring(at) : "");
        }
        return email.charAt(0) + "*".repeat(at - 1) + email.substring(at);
    }

    /** Masked KYC summary pushed to core banking, e.g. "PAN XXXXXX234F | AADHAAR XXXX XXXX 1234". */
    public static String kycSummary(String pan, String aadhaarLast4) {
        StringBuilder sb = new StringBuilder();
        if (pan != null && !pan.isBlank()) {
            sb.append("PAN ").append(pan(pan));
        }
        if (aadhaarLast4 != null && !aadhaarLast4.isBlank()) {
            if (sb.length() > 0) {
                sb.append(" | ");
            }
            sb.append("AADHAAR ").append(aadhaarFromLast4(aadhaarLast4));
        }
        return sb.length() == 0 ? "KYC PENDING" : sb.toString();
    }
}
