package com.sanchay.los.model;

public enum Role {
    LOAN_OFFICER("Loan Officer"),
    REVIEWER("Reviewer"),
    CREDIT_OFFICER("Credit Officer"),
    DISBURSEMENT_OFFICER("Disbursement Officer"),
    AUDITOR("Auditor"),
    ADMIN("Administrator");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
