package com.finyak4.sms.database;

import com.finyak4.sms.exception.StudentManagementException;

/**
 * Unchecked exception signalling that a database operation could not be completed.
 *
 * <p>The persistence layer wraps low-level {@link java.sql.SQLException}s in this type
 * so that callers (service and presentation layers) are not forced to depend on JDBC
 * types, while the original exception is always preserved as the {@link #getCause() cause}
 * for diagnostics and logging.</p>
 */
public class DatabaseException extends StudentManagementException {

    /**
     * Creates a new exception with the given detail message.
     *
     * @param message a human-readable description of the failure
     */
    public DatabaseException(String message) {
        super(message);
    }

    /**
     * Creates a new exception with the given detail message and underlying cause.
     *
     * @param message a human-readable description of the failure
     * @param cause   the underlying exception (typically a {@link java.sql.SQLException})
     */
    public DatabaseException(String message, Throwable cause) {
        super(message, cause);
    }
}
