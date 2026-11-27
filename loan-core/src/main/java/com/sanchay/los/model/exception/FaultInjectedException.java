package com.sanchay.los.model.exception;

// demo only, used to show rollback
public class FaultInjectedException extends LosException {
    public FaultInjectedException(String point) {
        super("FAULT_INJECTED", "Controlled failure injected at " + point
                + " after the first insert and before commit. The transaction was rolled back.");
    }
}
