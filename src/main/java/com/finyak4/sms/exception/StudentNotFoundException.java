package com.finyak4.sms.exception;

/**
 * Thrown when an update, removal, or enrollment operation references a {@code studentID}
 * that does not exist in the database.
 */
public class StudentNotFoundException extends StudentManagementException {

    /** The missing student identifier. */
    private final String studentID;

    /**
     * Creates a new exception for the given missing student ID.
     *
     * @param studentID the identifier that could not be found
     */
    public StudentNotFoundException(String studentID) {
        super("No student found with ID '" + studentID + "'.");
        this.studentID = studentID;
    }

    /**
     * Returns the student identifier that was not found.
     *
     * @return the missing student ID
     */
    public String getStudentID() {
        return studentID;
    }
}
