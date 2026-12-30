package com.finyak4.sms.exception;

/**
 * Thrown when a student's name is null, blank, or contains disallowed characters
 * (anything other than Unicode letters, spaces, and hyphens).
 */
public class InvalidNameException extends ValidationException {

    /**
     * Creates a new exception with the given detail message.
     *
     * @param message a description of the name validation failure
     */
    public InvalidNameException(String message) {
        super(message);
    }

    /**
     * Creates a new exception with the given detail message and cause.
     *
     * @param message a description of the name validation failure
     * @param cause   the underlying cause
     */
    public InvalidNameException(String message, Throwable cause) {
        super(message, cause);
    }
}
