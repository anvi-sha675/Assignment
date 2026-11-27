package com.sanchay.los.model;

// code is the prefix of the application number (PL / EL)
public enum Product {
    PERSONAL("PL", "Personal Loan"),
    EDUCATION("EL", "Education Loan");

    private final String code;
    private final String displayName;

    Product(String code, String displayName) {
        this.code = code;
        this.displayName = displayName;
    }

    public String code() {
        return code;
    }

    public String displayName() {
        return displayName;
    }
}
