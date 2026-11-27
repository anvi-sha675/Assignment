package com.sanchay.los.model.exception;

public class AuthorizationException extends LosException {
    public AuthorizationException(String code, String message) {
        super(code, message);
    }
}
