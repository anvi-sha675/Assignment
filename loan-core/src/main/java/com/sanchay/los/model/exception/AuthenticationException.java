package com.sanchay.los.model.exception;

public class AuthenticationException extends LosException {
    public AuthenticationException(String code, String message) {
        super(code, message);
    }
}
