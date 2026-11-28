package com.sanchay.los.model.exception;

import java.util.Map;

public class DataAccessException extends LosException {
    public DataAccessException(String message, Throwable cause) {
        super("DATA_ACCESS_ERROR", message, Map.of(), cause);
    }
}
