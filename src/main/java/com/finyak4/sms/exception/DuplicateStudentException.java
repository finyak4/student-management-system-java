package com.finyak4.sms.exception;

/**
 * Thrown when attempting to create or import a student whose {@code studentID} already
 * exists in the database or appears more than once in the same batch.
 */
public class DuplicateStudentException extends StudentManagementException {

    /** The conflicting student identifier. */
    private final String studentID;

    /**
     * Creates a new exception for the given duplicate student ID.
     *
     * @param studentID the conflicting student identifier
     */
    public DuplicateStudentException(String studentID) {
        super("A student with ID '" + studentID + "' already exists.");
        this.studentID = studentID;
    }

    /**
     * Creates a new exception with a custom message and conflicting student ID.
     *
     * @param studentID the conflicting student identifier
     * @param message   the detail message
     */
    public DuplicateStudentException(String studentID, String message) {
        super(message);
        this.studentID = studentID;
    }

    /**
     * Returns the conflicting student identifier.
     *
     * @return the duplicate student ID
     */
    public String getStudentID() {
        return studentID;
    }
}
