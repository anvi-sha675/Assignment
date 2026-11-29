package com.sanchay.los.model.exception;

import java.util.Map;

/** Unexpected database failure, wrapping the SQLException (HTTP 500, details never leak SQL). */
public class DataAccessException extends LosException {
    public DataAccessException(String message, Throwable cause) {
        super("DATA_ACCESS_ERROR", message, Map.of(), cause);
    }
}
