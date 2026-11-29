package com.sanchay.los.model.exception;

/** Thrown deliberately by the demo fault-injection switch to prove rollback (HTTP 500). */
public class FaultInjectedException extends LosException {
    public FaultInjectedException(String point) {
        super("FAULT_INJECTED", "Controlled failure injected at " + point
                + " after the first insert and before commit. The transaction was rolled back.");
    }
}
