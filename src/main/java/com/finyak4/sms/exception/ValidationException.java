package com.finyak4.sms.exception;

/**
 * Base exception for input validation failures (such as invalid student names, ages,
 * or grades).
 */
public class ValidationException extends StudentManagementException {

    /**
     * Creates a new validation exception with the given detail message.
     *
     * @param message a human-readable explanation of which validation rule failed
     */
    public ValidationException(String message) {
        super(message);
    }

    /**
     * Creates a new validation exception with the given detail message and cause.
     *
     * @param message a human-readable explanation of which validation rule failed
     * @param cause   the underlying cause
     */
    public ValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
