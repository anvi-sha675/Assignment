package com.sanchay.los.model.exception;

/** The user is authenticated but not allowed to do this (role or maker-checker), HTTP 403. */
public class AuthorizationException extends LosException {
    public AuthorizationException(String code, String message) {
        super(code, message);
    }
}
