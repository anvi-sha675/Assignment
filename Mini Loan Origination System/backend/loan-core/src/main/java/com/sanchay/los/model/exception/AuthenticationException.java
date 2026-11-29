package com.sanchay.los.model.exception;

/** Login failed (bad credentials, locked or inactive account), HTTP 401. */
public class AuthenticationException extends LosException {
    public AuthenticationException(String code, String message) {
        super(code, message);
    }
}
