package com.bridge360.common;

import java.util.Map;

public final class ApiException extends RuntimeException {
    private final int status;
    private final Map<String, String> errors;

    public ApiException(int status, String message) {
        this(status, message, Map.of());
    }

    public ApiException(int status, String message, Map<String, String> errors) {
        super(message);
        this.status = status;
        this.errors = errors;
    }

    public int status() {
        return status;
    }

    public Map<String, String> errors() {
        return errors;
    }
}
