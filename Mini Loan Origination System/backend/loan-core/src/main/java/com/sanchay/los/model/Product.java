package com.sanchay.los.model;

/** Loan products. The code prefixes application numbers, e.g. PL/BR001/2026/000123. */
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
