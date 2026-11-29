package com.sanchay.los.model.exception;

/** Requested record does not exist (HTTP 404). */
public class NotFoundException extends LosException {
    public NotFoundException(String message) {
        super("NOT_FOUND", message);
    }
}
