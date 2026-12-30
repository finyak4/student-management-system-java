package com.finyak4.sms.exception;

/**
 * Thrown when a student's grade is outside the valid 0.0 to 100.0 range, is {@code NaN},
 * or has more than two decimal places.
 */
public class InvalidGradeException extends ValidationException {

    /**
     * Creates a new exception with the given detail message.
     *
     * @param message a description of the grade validation failure
     */
    public InvalidGradeException(String message) {
        super(message);
    }

    /**
     * Creates a new exception with the given detail message and cause.
     *
     * @param message a description of the grade validation failure
     * @param cause   the underlying cause
     */
    public InvalidGradeException(String message, Throwable cause) {
        super(message, cause);
    }
}
