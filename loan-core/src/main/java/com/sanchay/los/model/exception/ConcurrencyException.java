package com.sanchay.los.model.exception;

// update hit 0 rows, someone changed it first
public class ConcurrencyException extends LosException {
    public ConcurrencyException(String message) {
        super("CONCURRENT_MODIFICATION", message);
    }
}
