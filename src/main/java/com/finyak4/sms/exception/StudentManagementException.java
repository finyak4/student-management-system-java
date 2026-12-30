package com.finyak4.sms.exception;

/**
 * Base unchecked exception for all domain, persistence, I/O, and business-logic errors
 * in the Student Management System.
 *
 * <p>Having a single root {@link RuntimeException} enables consistent error handling across
 * the repository, service, and GUI layers without forcing callers to declare checked
 * exceptions in lambdas, streams, or event listeners.</p>
 */
public class StudentManagementException extends RuntimeException {

    /**
     * Creates a new exception with the given detail message.
     *
     * @param message a human-readable description of the error
     */
    public StudentManagementException(String message) {
        super(message);
    }

    /**
     * Creates a new exception with the given detail message and underlying cause.
     *
     * @param message a human-readable description of the error
     * @param cause   the underlying cause
     */
    public StudentManagementException(String message, Throwable cause) {
        super(message, cause);
    }
}
