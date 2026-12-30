package com.finyak4.sms.exception;

/**
 * Thrown when a student's age falls outside the valid university range (18 to 100 inclusive).
 */
public class InvalidAgeException extends ValidationException {

    /**
     * Creates a new exception with the given detail message.
     *
     * @param message a description of the age validation failure
     */
    public InvalidAgeException(String message) {
        super(message);
    }

    /**
     * Creates a new exception with the given detail message and cause.
     *
     * @param message a description of the age validation failure
     * @param cause   the underlying cause
     */
    public InvalidAgeException(String message, Throwable cause) {
        super(message, cause);
    }
}
