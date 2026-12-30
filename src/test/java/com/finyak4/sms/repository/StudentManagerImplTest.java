package com.finyak4.sms.repository;

import com.finyak4.sms.database.DatabaseConfig;
import com.finyak4.sms.domain.Course;
import com.finyak4.sms.domain.Student;
import com.finyak4.sms.exception.CsvTransferException;
import com.finyak4.sms.exception.DuplicateStudentException;
import com.finyak4.sms.exception.StudentNotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for {@link StudentManagerImpl} using an in-memory SQLite database
 * (and temporary files for CSV and concurrent file-backed persistence tests).
 */
class StudentManagerImplTest {

    private StudentManagerImpl manager;

    @BeforeEach
    void setUp() {
        manager = StudentManagerImpl.getInstance("jdbc:sqlite::memory:");
    }

    @AfterEach
    void tearDown() {
        if (manager != null) {
            manager.shutdown();
        }
    }

    @Test
    void crudBatchVersioningAndCascadeDelete() {
        assertEquals(4, manager.getSchemaVersion());

        manager.saveCourse("CS101", "Intro to CS", 6);
        manager.saveCourse("MATH201", "Linear Algebra", 4);
        manager.saveCourse("DB301", "Databases", 5);

        List<Course> courses = manager.getAllCourses();
        assertEquals(3, courses.size());

        Student s1 = new Student("STU-1", "Anna Nowak-Kowalska", 21, 90.0,
                LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("CS101", "MATH201")));
        Student s2 = new Student("STU-2", "Jan Kowalski", 23, 80.5,
                LocalDate.of(2024, 10, 1), new ArrayList<>(List.of("CS101")));
        Student s3 = new Student("STU-3", "Zofia Zielinska", 19, 95.25,
                LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("DB301")));

        manager.addStudent(s1);
        manager.addStudents(List.of(s2, s3));
        assertEquals(1, manager.getStudentVersion("STU-1"));

        // Duplicate student ID must throw DuplicateStudentException
        Student dup = new Student("STU-1", "Other Name", 20, 70.0, LocalDate.now(), new ArrayList<>());
        assertThrows(DuplicateStudentException.class, () -> manager.addStudent(dup));

        // Sorting with default and custom comparator
        List<Student> defaultOrder = manager.displayAllStudents();
        assertEquals(List.of("STU-1", "STU-2", "STU-3"),
                defaultOrder.stream().map(Student::getStudentID).toList());
        List<Student> byGradeDesc = manager.displayAllStudents(
                Comparator.comparingDouble(Student::getGrade).reversed());
        assertEquals("STU-3", byGradeDesc.get(0).getStudentID());

        // Enrollment grades preserved across updateStudent
        manager.setEnrollmentGrade("STU-1", "CS101", 98.0);
        manager.setEnrollmentGrade("STU-1", "MATH201", 80.0);

        Student updated = new Student("STU-1", "Anna Nowak-Kowalska", 22, 92.5,
                LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("CS101", "DB301")));
        manager.updateStudent("STU-1", updated);
        assertEquals(2, manager.getStudentVersion("STU-1"));
        assertEquals(Map.of("CS101", 98.0), manager.getEnrollmentGrades("STU-1"));

        // Partial update keeps untouched fields and increments version again
        Student partial = manager.updateStudentPartial("STU-1", null, 23, null, null, null);
        assertEquals(23, partial.getAge());
        assertEquals(92.5, partial.getGrade());
        assertEquals(3, manager.getStudentVersion("STU-1"));

        // Batch update
        Student s2Updated = new Student("STU-2", "Jan Kowalski", 24, 86.0,
                LocalDate.of(2024, 10, 1), new ArrayList<>(List.of("CS101", "DB301")));
        manager.updateStudents(List.of(s2Updated));
        assertEquals(24, manager.findStudentById("STU-2").orElseThrow().getAge());
        assertEquals(2, manager.getStudentVersion("STU-2"));

        // Remove cascades enrollments while keeping courses
        manager.removeStudent("STU-1");
        assertTrue(manager.findStudentById("STU-1").isEmpty());
        assertTrue(manager.getEnrollmentGrades("STU-1").isEmpty());
        assertTrue(manager.getCourseCredits().containsKey("CS101"));

        assertThrows(StudentNotFoundException.class, () -> manager.removeStudent("NO-SUCH-ID"));
    }

    @Test
    void triggersUpdateAverageGradeCacheAndOutlierFilteringWorks() {
        assertEquals(0.0, manager.getCachedAverageGrade(), 1e-6);
        assertEquals(0.0, manager.calculateAverageGrade(), 1e-6);

        // 4 normal students (~85) + 1 extreme outlier (5.0)
        manager.addStudents(List.of(
                new Student("S1", "Alice One", 20, 82.0, LocalDate.of(2024, 10, 1), new ArrayList<>(List.of("CS101"))),
                new Student("S2", "Bob Two", 21, 84.0, LocalDate.of(2024, 10, 1), new ArrayList<>(List.of("CS101"))),
                new Student("S3", "Cara Three", 22, 86.0, LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("MATH201"))),
                new Student("S4", "Dan Four", 23, 88.0, LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("MATH201"))),
                new Student("S5", "Eve Outlier", 20, 5.0, LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("CS101")))
        ));

        // Raw trigger-maintained cache includes the outlier: (82+84+86+88+5)/5 = 69.0
        assertEquals(69.0, manager.getCachedAverageGrade(), 1e-6);

        // Stream-based calculateAverageGrade filters the 5.0 outlier: (82+84+86+88)/4 = 85.0
        assertEquals(85.0, manager.calculateAverageGrade(), 1e-6);

        // Filtered by course and date range
        assertEquals(87.0, manager.calculateAverageGrade("MATH201", null, null), 1e-6);
        assertEquals(83.0, manager.calculateAverageGrade(null, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31)), 1e-6);

        // Updating and deleting updates the trigger cache automatically
        manager.removeStudent("S5");
        assertEquals(85.0, manager.getCachedAverageGrade(), 1e-6);
    }

    @Test
    void searchStudentsSupportsSqlLikeAndFuzzyTypoFallback() {
        manager.addStudents(List.of(
                new Student("STU-101", "Anna Nowak-Kowalska", 21, 91.0,
                        LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("CS101", "DB301"))),
                new Student("STU-202", "Jan Kowalski", 22, 82.0,
                        LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("MATH201")))
        ));

        // Blank query returns all
        assertEquals(2, manager.searchStudents(" ").size());
        // SQL LIKE by name, ID, and course
        assertEquals(1, manager.searchStudents("nowak").size());
        assertEquals(1, manager.searchStudents("202").size());
        assertEquals(1, manager.searchStudents("db301").size());
        // Fuzzy fallback for typos ("Kowalsky" matches both Kowalska and Kowalski; "Nowek" matches only Nowak)
        List<Student> fuzzyBoth = manager.searchStudents("Kowalsky");
        assertEquals(2, fuzzyBoth.size());
        List<Student> fuzzySingle = manager.searchStudents("Nowek");
        assertEquals(1, fuzzySingle.size());
        assertEquals("STU-101", fuzzySingle.get(0).getStudentID());
    }

    @Test
    void csvExportAndImportRoundTripAndConflictHandling(@TempDir Path tempDir) throws Exception {
        manager.addStudents(List.of(
                new Student("CSV-1", "Anna Nowak-Kowalska", 21, 91.50,
                        LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("CS101", "DB301"))),
                new Student("CSV-2", "Jan Kowalski", 23, 84.25,
                        LocalDate.of(2024, 10, 1), new ArrayList<>())
        ));

        Path csvFile = tempDir.resolve("students.csv");
        manager.exportStudentsToCSV(csvFile.toString());
        assertTrue(Files.exists(csvFile));

        // Re-importing into the same DB causes a duplicate conflict wrapped in CsvTransferException
        assertThrows(CsvTransferException.class, () -> manager.importStudentsFromCSV(csvFile.toString()));

        // Fresh DB imports cleanly
        manager.shutdown();
        manager = StudentManagerImpl.getInstance("jdbc:sqlite::memory:");
        manager.importStudentsFromCSV(csvFile.toString());

        List<Student> imported = manager.displayAllStudents();
        assertEquals(2, imported.size());
        assertEquals(List.of("CS101", "DB301"), manager.findStudentById("CSV-1").orElseThrow().getCourses());

        // Malformed CSV fails atomically without inserting anything
        Path badCsv = tempDir.resolve("bad.csv");
        Files.writeString(badCsv, "studentID,name,age,grade,enrollmentDate,courses\nBAD-1,Good Name,15,90.0,2025-10-01,CS101\n");
        assertThrows(CsvTransferException.class, () -> manager.importStudentsFromCSV(badCsv.toString()));
    }

    @Test
    void concurrentWritesOnFileBackedSqliteSucceed(@TempDir Path tempDir) throws Exception {
        manager.shutdown();
        Path dbPath = tempDir.resolve("concurrent.db");
        DatabaseConfig cfg = new DatabaseConfig("jdbc:sqlite:" + dbPath, null, null, 4, 5000);
        manager = StudentManagerImpl.getInstance(cfg);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                final int idx = i;
                tasks.add(() -> {
                    Student st = new Student("CONC-" + idx, "Student " + (char) ('A' + idx),
                            20 + idx, 75.0 + idx, LocalDate.of(2025, 1, 1), new ArrayList<>(List.of("CS101")));
                    manager.addStudent(st);
                    return null;
                });
            }
            for (Future<Void> f : pool.invokeAll(tasks)) {
                f.get();
            }
        } finally {
            pool.shutdown();
        }
        assertEquals(8, manager.displayAllStudents().size());
    }
}
