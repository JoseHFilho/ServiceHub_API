package com.servicehub.exception;

public class InvalidTransitionException extends BusinessConflictException {
    public InvalidTransitionException(String message) {
        super(message);
    }
}
