package com.sanchay.los.model;

/** RBAC roles. Maker-checker rules are enforced in the services on top of these. */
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
