package com.finyak4.sms.domain;

/**
 * Immutable domain representation of a university course.
 *
 * @param courseCode the unique course code (e.g., {@code CS101})
 * @param courseName the descriptive name of the course, or {@code null}
 * @param credits    the credit weight (&ge; 0), or {@code null} if unspecified
 */
public record Course(String courseCode, String courseName, Integer credits) {

    /**
     * Validates and normalizes the course fields.
     *
     * @throws IllegalArgumentException if {@code courseCode} is blank or {@code credits} is negative
     */
    public Course {
        if (courseCode == null || courseCode.isBlank()) {
            throw new IllegalArgumentException("Course code cannot be null or blank.");
        }
        courseCode = courseCode.trim();
        courseName = (courseName != null && !courseName.isBlank()) ? courseName.trim() : null;
        if (credits != null && credits < 0) {
            throw new IllegalArgumentException("Course credits cannot be negative, was " + credits);
        }
    }

    /**
     * Formats the course for UI lists and logs.
     *
     * @return a readable label combining code, name, and credits
     */
    public String displayLabel() {
        StringBuilder sb = new StringBuilder(courseCode);
        if (courseName != null) {
            sb.append(" - ").append(courseName);
        }
        if (credits != null) {
            sb.append(" (").append(credits).append(" cr)");
        }
        return sb.toString();
    }
}
