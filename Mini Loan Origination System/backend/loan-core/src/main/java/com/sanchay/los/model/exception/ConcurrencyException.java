package com.sanchay.los.model.exception;

/** Optimistic/guarded update affected 0 rows: someone else changed the record first (HTTP 409). */
public class ConcurrencyException extends LosException {
    public ConcurrencyException(String message) {
        super("CONCURRENT_MODIFICATION", message);
    }
}
