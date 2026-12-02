package com.finyak4.sms.domain;

import com.finyak4.sms.exception.InvalidAgeException;
import com.finyak4.sms.exception.InvalidGradeException;
import com.finyak4.sms.exception.InvalidNameException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Represents a university student with validated personal details,
 * academic grade, enrollment date, and enrolled courses.
 */
public class Student {

    /** Unique alphanumeric identifier for the student. */
    private final String studentID;

    /** Full name of the student (letters, spaces, and hyphens only). */
    private String name;

    /** Age of the student (between 18 and 100 inclusive). */
    private int age;

    /** Overall grade average (between 0.0 and 100.0, up to two decimal places). */
    private double grade;

    /** Date the student enrolled in the university. */
    private LocalDate enrollmentDate;

    /** List of course codes the student is currently enrolled in. */
    private ArrayList<String> courses;

    /**
     * Constructs a new Student with basic details, defaulting to today's
     * enrollment date and an empty course list.
     *
     * @param name  the student's full name
     * @param age   the student's age (18–100)
     * @param grade the student's overall grade (0.0–100.0, max 2 decimal places)
     * @throws InvalidNameException  if the name is invalid
     * @throws InvalidAgeException   if the age is out of range
     * @throws InvalidGradeException if the grade is out of range or exceeds 2 decimal places
     */
    public Student(String name, int age, double grade) throws InvalidAgeException, InvalidNameException, InvalidGradeException {
        this(UUID.randomUUID().toString(), name, age, grade, LocalDate.now(), new ArrayList<>());
    }

    /**
     * Constructs a new Student with all attributes and an auto-generated UUID.
     *
     * @param name           the student's full name
     * @param age            the student's age (18–100)
     * @param grade          the student's overall grade (0.0–100.0, max 2 decimal places)
     * @param enrollmentDate the date of enrollment (defaults to today if null)
     * @param courses        initial list of course codes (defaults to empty if null)
     * @throws InvalidNameException  if the name is invalid
     * @throws InvalidAgeException   if the age is out of range
     * @throws InvalidGradeException if the grade is out of range or exceeds 2 decimal places
     */
    public Student(String name, int age, double grade, LocalDate enrollmentDate, ArrayList<String> courses) throws InvalidAgeException, InvalidNameException, InvalidGradeException {
        this(UUID.randomUUID().toString(), name, age, grade, enrollmentDate, courses);
    }

    /**
     * Constructs a Student with an explicit studentID (useful when loading existing
     * records from the database or importing from CSV).
     *
     * @param studentID      the unique alphanumeric student identifier
     * @param name           the student's full name
     * @param age            the student's age (18–100)
     * @param grade          the student's overall grade (0.0–100.0, max 2 decimal places)
     * @param enrollmentDate the date of enrollment (defaults to today if null)
     * @param courses        initial list of course codes (defaults to empty if null)
     * @throws IllegalArgumentException if studentID is null or blank
     * @throws InvalidNameException     if the name is invalid
     * @throws InvalidAgeException      if the age is out of range
     * @throws InvalidGradeException    if the grade is out of range or exceeds 2 decimal places
     */
    public Student(String studentID, String name, int age, double grade,
                   LocalDate enrollmentDate, ArrayList<String> courses) throws InvalidGradeException, InvalidAgeException, InvalidNameException {
        if (studentID == null || studentID.isBlank()) {
            throw new IllegalArgumentException("Student ID cannot be null or blank.");
        }
        this.studentID = studentID.trim();
        setName(name);
        setAge(age);
        setGrade(grade);
        setEnrollmentDate(enrollmentDate);
        setCourses(courses);
    }

    // --- Getters ---

    /**
     * Returns the student's unique identifier.
     *
     * @return the student ID
     */
    public String getStudentID() {
        return studentID;
    }

    /**
     * Returns the student's full name.
     *
     * @return the student's name
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the student's age.
     *
     * @return the student's age
     */
    public int getAge() {
        return age;
    }

    /**
     * Returns the student's overall grade average.
     *
     * @return the student's grade
     */
    public double getGrade() {
        return grade;
    }

    /**
     * Returns the student's enrollment date.
     *
     * @return the enrollment date
     */
    public LocalDate getEnrollmentDate() {
        return enrollmentDate;
    }

    /**
     * Returns a defensive copy of the student's enrolled courses.
     *
     * @return a new ArrayList containing the enrolled course codes
     */
    public ArrayList<String> getCourses() {
        return new ArrayList<>(courses);
    }

    // --- Setters ---

    /**
     * Sets the student's full name after validating format.
     *
     * @param name the full name (letters, spaces, and hyphens only)
     * @throws InvalidNameException if the name is null, blank, or contains invalid characters
     */
    public void setName(String name) throws InvalidNameException {
        if (name == null || name.isBlank()) {
            throw new InvalidNameException("Student name cannot be empty.");
        }
        String trimmed = name.trim();
        if (!trimmed.matches("^[\\p{L}]+([\\s-][\\p{L}]+)*$")) {
            throw new InvalidNameException(
                    "Name must contain only letters, spaces, and hyphens (e.g., 'Anna Nowak-Kowalska')."
            );
        }
        this.name = trimmed;
    }

    /**
     * Sets the student's age.
     *
     * @param age the age, which must be between 18 and 100 inclusive
     * @throws InvalidAgeException if the age is outside the 18–100 range
     */
    public void setAge(int age) throws InvalidAgeException {
        if (age < 18 || age > 100) {
            throw new InvalidAgeException("Age must be between 18 and 100.");
        }
        this.age = age;
    }

    /**
     * Sets the student's overall grade average.
     *
     * @param grade the grade between 0.0 and 100.0, with at most two decimal places
     * @throws InvalidGradeException if the grade is NaN, out of range, or exceeds 2 decimal places
     */
    public void setGrade(double grade) throws InvalidGradeException {
        if (Double.isNaN(grade) || grade < 0.0 || grade > 100.0) {
            throw new InvalidGradeException("Grade must be between 0.0 and 100.0.");
        }
        if (Math.abs(grade * 100 - Math.round(grade * 100)) > 1e-9) {
            throw new InvalidGradeException("Grade cannot have more than two decimal places.");
        }
        this.grade = grade;
    }

    /**
     * Sets the student's enrollment date. Defaults to the current date if null.
     *
     * @param enrollmentDate the enrollment date
     */
    public void setEnrollmentDate(LocalDate enrollmentDate) {
        this.enrollmentDate = (enrollmentDate != null) ? enrollmentDate : LocalDate.now();
    }

    /**
     * Replaces the student's course list with a defensive copy of the provided list.
     *
     * @param courses the new list of course codes (defaults to empty if null)
     */
    public void setCourses(ArrayList<String> courses) {
        this.courses = (courses != null) ? new ArrayList<>(courses) : new ArrayList<>();
    }

    // --- Course Management ---

    /**
     * Enrolls the student in a course if it is not already in their list.
     *
     * @param courseCode the course code to add
     * @return true if the course was added, false if it was already present
     * @throws IllegalArgumentException if courseCode is null or blank
     */
    public boolean addCourse(String courseCode) {
        if (courseCode == null || courseCode.isBlank()) {
            throw new IllegalArgumentException("Course code cannot be null or blank.");
        }
        String normalized = courseCode.trim();
        if (courses.contains(normalized)) {
            return false;
        }
        return courses.add(normalized);
    }

    /**
     * Removes a course from the student's enrolled list.
     *
     * @param courseCode the course code to remove
     * @return true if the course was found and removed, false otherwise
     */
    public boolean removeCourse(String courseCode) {
        if (courseCode == null || courseCode.isBlank()) {
            return false;
        }
        return courses.remove(courseCode.trim());
    }

    // --- Core Methods ---

    /**
     * Formats and returns the student's details as a multi-line string,
     * using StringBuilder and streams to process enrolled courses.
     *
     * @return a formatted string representation of the student
     */
    public String displayInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("Student ID: ").append(studentID).append("\n")
                .append("Name: ").append(name).append("\n")
                .append("Age: ").append(age).append("\n")
                .append("Grade: ").append(String.format("%.2f", grade)).append("\n")
                .append("Enrollment Date: ").append(enrollmentDate).append("\n")
                .append("Courses: ");

        if (courses == null || courses.isEmpty()) {
            sb.append("None");
        } else {
            String courseList = courses.stream()
                    .map(String::trim)
                    .collect(Collectors.joining(", "));
            sb.append(courseList);
        }
        return sb.toString();
    }

    /**
     * Computes the student's GPA on a 6.0 scale based on their overall grade.
     *
     * @return the calculated GPA between 0.0 and 6.0
     */
    public double calculateGPA() {
        return (grade / 100.0) * 6.0;
    }

    /**
     * Computes a weighted GPA on a 6.0 scale using per-course grades and credit weights.
     * Falls back to the unweighted GPA if maps are null or no matching courses exist.
     *
     * @param courseGrades  map of course codes to percentage grades (0.0–100.0)
     * @param courseCredits map of course codes to integer credit weights
     * @return the weighted GPA between 0.0 and 6.0
     */
    public double calculateGPA(Map<String, Double> courseGrades, Map<String, Integer> courseCredits) {
        if (courseGrades == null || courseCredits == null || courses.isEmpty()) {
            return calculateGPA();
        }
        double totalPoints = 0.0;
        int totalCredits = 0;

        for (String course : courses) {
            if (courseGrades.containsKey(course) && courseCredits.containsKey(course)) {
                double gpaPoints = (courseGrades.get(course) / 100.0) * 6.0;
                int credits = courseCredits.get(course);
                totalPoints += gpaPoints * credits;
                totalCredits += credits;
            }
        }
        return totalCredits == 0 ? calculateGPA() : totalPoints / totalCredits;
    }

    /**
     * Compares this student to another object for equality based solely on studentID.
     *
     * @param o the object to compare with
     * @return true if the other object is a Student with the same studentID
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Student student = (Student) o;
        return Objects.equals(studentID, student.studentID);
    }

    /**
     * Generates a hash code based on studentID for compatibility with hash-based collections.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(studentID);
    }
}