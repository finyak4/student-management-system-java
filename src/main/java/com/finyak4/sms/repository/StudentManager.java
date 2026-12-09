package com.finyak4.sms.repository;

import com.finyak4.sms.domain.Student;

import java.util.ArrayList;
import java.util.Comparator;

/**
 * Defines the contract for managing student records, including CRUD operations,
 * searching, sorting, grade analytics, and CSV data transfer.
 */
public interface StudentManager {

    /**
     * Adds a new student to the database.
     *
     * @param student the student to add
     */
    void addStudent(Student student);

    /**
     * Removes a student from the database by their unique ID.
     *
     * @param studentID the unique identifier of the student to remove
     */
    void removeStudent(String studentID);

    /**
     * Updates an existing student's details.
     *
     * @param studentID      the ID of the student to update
     * @param updatedStudent the student object containing updated values
     */
    void updateStudent(String studentID, Student updatedStudent);

    /**
     * Retrieves all students from the database in default sorted order.
     *
     * @return a sorted list of all students
     */
    ArrayList<Student> displayAllStudents();

    /**
     * Retrieves all students sorted using a custom comparator (e.g., by name, age, or grade).
     *
     * @param comparator the comparator defining the sort order
     * @return a sorted list of all students
     */
    ArrayList<Student> displayAllStudents(Comparator<Student> comparator);

    /**
     * Computes the average grade of all students, filtering anomalous outliers.
     *
     * @return the average grade
     */
    double calculateAverageGrade();

    /**
     * Searches students by name, ID, or enrolled course.
     *
     * @param query the search term
     * @return a list of matching students
     */
    ArrayList<Student> searchStudents(String query);

    /**
     * Exports all student records to a CSV file.
     *
     * @param filePath the destination file path
     */
    void exportStudentsToCSV(String filePath);

    /**
     * Imports student records from a CSV file into the database.
     *
     * @param filePath the source CSV file path
     */
    void importStudentsFromCSV(String filePath);
}