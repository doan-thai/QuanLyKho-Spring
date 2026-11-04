package com.syncstock.common.security;

public class SessionValidationUnavailableException extends RuntimeException {
    public SessionValidationUnavailableException() {
        super("Session validation is unavailable");
    }
}
