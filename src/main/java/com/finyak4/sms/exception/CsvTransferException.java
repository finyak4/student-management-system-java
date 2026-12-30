package com.finyak4.sms.exception;

/**
 * Thrown when exporting students to CSV or importing/parsing students from CSV fails due
 * to I/O errors, malformed rows, validation errors, or import conflicts.
 */
public class CsvTransferException extends StudentManagementException {

    /**
     * Creates a new CSV transfer exception with the given detail message.
     *
     * @param message a description of the export or import failure
     */
    public CsvTransferException(String message) {
        super(message);
    }

    /**
     * Creates a new CSV transfer exception with the given detail message and cause.
     *
     * @param message a description of the export or import failure
     * @param cause   the underlying I/O, parsing, or validation exception
     */
    public CsvTransferException(String message, Throwable cause) {
        super(message, cause);
    }
}
