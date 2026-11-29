package com.sanchay.los.model;

public enum UtilityName {
    OVERDUE_REVIEW("Overdue Review"),
    CORE_DATA_PUSH("CoreDataPush");

    private final String label;

    UtilityName(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
