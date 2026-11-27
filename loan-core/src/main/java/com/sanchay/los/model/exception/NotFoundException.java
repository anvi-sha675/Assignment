package com.sanchay.los.model.exception;

public class NotFoundException extends LosException {
    public NotFoundException(String message) {
        super("NOT_FOUND", message);
    }
}
