package com.finyak4.sms.service;

import com.finyak4.sms.domain.Student;
import com.finyak4.sms.exception.InvalidAgeException;
import com.finyak4.sms.exception.InvalidGradeException;
import com.finyak4.sms.exception.InvalidNameException;
import com.finyak4.sms.exception.ValidationException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;

/**
 * Factory class for constructing validated {@link Student} instances from domain arguments
 * or raw GUI form inputs (Factory design pattern).
 */
public final class StudentFactory {

    /** Prevents instantiation of this utility factory. */
    private StudentFactory() {
    }

    /**
     * Creates a new student with an auto-generated UUID, today's enrollment date, and an
     * empty course list.
     *
     * @param name  the student's full name
     * @param age   the student's age (18–100)
     * @param grade the student's grade (0.0–100.0, max 2 decimal places)
     * @return the newly created student
     * @throws InvalidNameException  if the name is invalid
     * @throws InvalidAgeException   if the age is out of range
     * @throws InvalidGradeException if the grade is invalid
     */
    public static Student createBasic(String name, int age, double grade) {
        return new Student(name, age, grade);
    }

    /**
     * Creates a student with either an explicit ID (if non-blank) or an auto-generated UUID
     * (if {@code studentID} is null or blank).
     *
     * @param studentID      optional explicit ID; auto-generated when null or blank
     * @param name           the student's full name
     * @param age            the student's age (18–100)
     * @param grade          the student's grade (0.0–100.0, max 2 decimal places)
     * @param enrollmentDate the enrollment date (defaults to today if null)
     * @param courses        enrolled course codes (defaults to empty if null)
     * @return the newly created student
     * @throws InvalidNameException  if the name is invalid
     * @throws InvalidAgeException   if the age is out of range
     * @throws InvalidGradeException if the grade is invalid
     */
    public static Student create(String studentID, String name, int age, double grade,
                                 LocalDate enrollmentDate, Collection<String> courses) {
        ArrayList<String> courseList = (courses != null) ? new ArrayList<>(courses) : new ArrayList<>();
        if (studentID == null || studentID.isBlank()) {
            return new Student(name, age, grade, enrollmentDate, courseList);
        }
        return new Student(studentID, name, age, grade, enrollmentDate, courseList);
    }

    /**
     * Parses raw text fields (such as those entered in a Swing form) and constructs a
     * validated {@link Student}.
     *
     * @param studentID      optional explicit ID (auto-generated when null or blank)
     * @param name           the student's full name
     * @param ageText        numeric age string
     * @param gradeText      numeric grade string (supports dot or comma decimal separator)
     * @param dateText       ISO-8601 date string ({@code yyyy-MM-dd}), or blank for today
     * @param courses        enrolled course codes (may be null)
     * @return the newly created student
     * @throws ValidationException if any text field cannot be parsed or fails validation
     */
    public static Student fromFormInput(String studentID, String name, String ageText,
                                        String gradeText, String dateText, Collection<String> courses) {
        int age;
        try {
            if (ageText == null || ageText.isBlank()) {
                throw new InvalidAgeException("Age is required.");
            }
            age = Integer.parseInt(ageText.trim());
        } catch (NumberFormatException e) {
            throw new InvalidAgeException("Age must be a valid whole number: '" + ageText + "'", e);
        }

        double grade;
        try {
            if (gradeText == null || gradeText.isBlank()) {
                throw new InvalidGradeException("Grade is required.");
            }
            grade = Double.parseDouble(gradeText.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new InvalidGradeException("Grade must be a valid decimal number: '" + gradeText + "'", e);
        }

        LocalDate enrollmentDate;
        if (dateText == null || dateText.isBlank()) {
            enrollmentDate = LocalDate.now();
        } else {
            try {
                enrollmentDate = LocalDate.parse(dateText.trim());
            } catch (DateTimeParseException e) {
                throw new ValidationException("Enrollment date must use yyyy-MM-dd format: '" + dateText + "'", e);
            }
        }

        return create(studentID, name, age, grade, enrollmentDate, courses);
    }
}
