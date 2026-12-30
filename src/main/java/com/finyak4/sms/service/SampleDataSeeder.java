package com.finyak4.sms.service;

import com.finyak4.sms.domain.Student;
import com.finyak4.sms.repository.StudentManagerImpl;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Idempotently populates an empty Student Management System database with realistic
 * sample courses, students, and per-course enrollment grades for demonstration and GUI
 * prototyping.
 */
public final class SampleDataSeeder {

    /** Prevents instantiation of this utility class. */
    private SampleDataSeeder() {
    }

    /**
     * Seeds sample courses, students, and enrollment grades if the database currently has
     * no students. Does nothing if student records already exist.
     *
     * @param manager the repository to populate
     * @return {@code true} if sample data was inserted, {@code false} if skipped
     * @throws NullPointerException if {@code manager} is null
     */
    public static boolean seedIfEmpty(StudentManagerImpl manager) {
        Objects.requireNonNull(manager, "manager must not be null");
        if (!manager.displayAllStudents().isEmpty()) {
            return false;
        }

        manager.saveCourse("CS101", "Introduction to Computer Science", 6);
        manager.saveCourse("CS202", "Data Structures and Algorithms", 6);
        manager.saveCourse("DB301", "Relational Database Systems", 5);
        manager.saveCourse("MATH201", "Linear Algebra", 5);
        manager.saveCourse("SE305", "Software Engineering", 4);

        List<Student> sampleStudents = List.of(
                new Student("STU-1001", "Anna Nowak-Kowalska", 21, 92.50,
                        LocalDate.of(2024, 10, 1), new ArrayList<>(List.of("CS101", "DB301", "SE305"))),
                new Student("STU-1002", "Jan Kowalski", 23, 84.25,
                        LocalDate.of(2023, 10, 1), new ArrayList<>(List.of("CS101", "CS202", "MATH201"))),
                new Student("STU-1003", "Maria Zielinska", 20, 96.00,
                        LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("CS202", "DB301"))),
                new Student("STU-1004", "Piotr Wisniewski", 24, 73.75,
                        LocalDate.of(2023, 10, 1), new ArrayList<>(List.of("MATH201", "SE305"))),
                new Student("STU-1005", "Elena Petrova", 22, 88.40,
                        LocalDate.of(2024, 10, 1), new ArrayList<>(List.of("CS101", "CS202", "DB301"))),
                new Student("STU-1006", "Lukas Weber", 19, 67.50,
                        LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("CS101", "MATH201")))
        );

        manager.addStudents(sampleStudents);

        manager.setEnrollmentGrade("STU-1001", "CS101", 95.0);
        manager.setEnrollmentGrade("STU-1001", "DB301", 91.0);
        manager.setEnrollmentGrade("STU-1001", "SE305", 90.5);
        manager.setEnrollmentGrade("STU-1002", "CS101", 82.0);
        manager.setEnrollmentGrade("STU-1002", "CS202", 86.5);
        manager.setEnrollmentGrade("STU-1003", "CS202", 97.0);
        manager.setEnrollmentGrade("STU-1003", "DB301", 95.0);
        return true;
    }
}
