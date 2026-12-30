package com.finyak4.sms.domain;

import com.finyak4.sms.exception.InvalidAgeException;
import com.finyak4.sms.exception.InvalidGradeException;
import com.finyak4.sms.exception.InvalidNameException;
import com.finyak4.sms.exception.ValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link Student}, {@link Course}, and validation exception hierarchy.
 */
class StudentTest {

    @Test
    void basicConstructorGeneratesUuidAndDefaults() {
        Student student = new Student("Anna Nowak-Kowalska", 21, 91.25);

        assertNotNull(student.getStudentID());
        assertFalse(student.getStudentID().isBlank());
        assertEquals("Anna Nowak-Kowalska", student.getName());
        assertEquals(21, student.getAge());
        assertEquals(91.25, student.getGrade(), 1e-9);
        assertEquals(LocalDate.now(), student.getEnrollmentDate());
        assertTrue(student.getCourses().isEmpty());
    }

    @Test
    void fullConstructorAndDefensiveCourseCopy() {
        ArrayList<String> inputCourses = new ArrayList<>(List.of("CS101", "DB301"));
        LocalDate date = LocalDate.of(2025, 10, 1);
        Student student = new Student("STU-01", "Jan Kowalski", 22, 85.5, date, inputCourses);

        inputCourses.add("HACKED");
        assertEquals(List.of("CS101", "DB301"), student.getCourses());

        ArrayList<String> returned = student.getCourses();
        returned.add("MUTATED");
        assertEquals(List.of("CS101", "DB301"), student.getCourses());
    }

    @Test
    void validationExceptionsExtendRuntimeValidationException() {
        assertInstanceOf(ValidationException.class, new InvalidNameException("bad name"));
        assertInstanceOf(RuntimeException.class, new InvalidAgeException("bad age"));
        assertInstanceOf(RuntimeException.class, new InvalidGradeException("bad grade"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "John123", "Anna@Nowak", "-Anna", "Anna-", "Anna  Nowak"})
    void invalidNamesThrowInvalidNameException(String invalidName) {
        assertThrows(InvalidNameException.class, () -> new Student(invalidName, 20, 80.0));
    }

    @Test
    void nullNameAndBlankIdThrowExpectedExceptions() {
        assertThrows(InvalidNameException.class, () -> new Student(null, 20, 80.0));
        assertThrows(IllegalArgumentException.class,
                () -> new Student("  ", "Anna Nowak", 20, 80.0, LocalDate.now(), null));
    }

    @ParameterizedTest
    @ValueSource(ints = {-5, 0, 17, 101, 150})
    void invalidAgesThrowInvalidAgeException(int invalidAge) {
        assertThrows(InvalidAgeException.class, () -> new Student("Anna Nowak", invalidAge, 80.0));
    }

    @Test
    void boundaryAgesAndGradesAreAccepted() {
        Student youngest = new Student("Anna Nowak", 18, 0.0);
        Student oldest = new Student("Jan Kowalski", 100, 100.0);
        assertEquals(18, youngest.getAge());
        assertEquals(0.0, youngest.getGrade());
        assertEquals(100, oldest.getAge());
        assertEquals(100.0, oldest.getGrade());
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.01, 100.01, 85.123, Double.NaN})
    void invalidGradesThrowInvalidGradeException(double invalidGrade) {
        assertThrows(InvalidGradeException.class, () -> new Student("Anna Nowak", 20, invalidGrade));
    }

    @Test
    void courseManagementAndDisplayInfo() {
        Student student = new Student("STU-7", "Maria Zielinska", 20, 90.0,
                LocalDate.of(2025, 1, 15), null);
        assertTrue(student.displayInfo().contains("Courses: None"));

        assertTrue(student.addCourse(" CS101 "));
        assertFalse(student.addCourse("CS101"));
        assertTrue(student.addCourse("MATH201"));
        assertThrows(IllegalArgumentException.class, () -> student.addCourse("  "));

        String info = student.displayInfo();
        assertTrue(info.contains("STU-7"));
        assertTrue(info.contains("CS101, MATH201"));

        assertTrue(student.removeCourse("CS101"));
        assertFalse(student.removeCourse("UNKNOWN"));
        assertFalse(student.removeCourse("  "));
    }

    @Test
    void calculateGpaUnweightedAndWeighted() {
        Student student = new Student("STU-8", "Elena Petrova", 21, 80.0,
                LocalDate.of(2025, 10, 1), new ArrayList<>(List.of("CS101", "MATH201")));

        assertEquals(4.8, student.calculateGPA(), 1e-6);

        Map<String, Double> grades = Map.of("CS101", 100.0, "MATH201", 50.0);
        Map<String, Integer> credits = Map.of("CS101", 6, "MATH201", 4);
        // (6.0 * 6 + 3.0 * 4) / 10 = 4.8
        assertEquals(4.8, student.calculateGPA(grades, credits), 1e-6);

        // Fallback to unweighted when maps are null or empty
        assertEquals(4.8, student.calculateGPA(null, credits), 1e-6);
        assertEquals(4.8, student.calculateGPA(Map.of(), Map.of()), 1e-6);
    }

    @Test
    void equalsAndHashCodeUseOnlyStudentId() {
        Student a = new Student("SAME-ID", "Anna Nowak", 20, 80.0, LocalDate.now(), null);
        Student b = new Student("SAME-ID", "Jan Kowalski", 25, 95.0, LocalDate.now(), null);
        Student c = new Student("OTHER-ID", "Anna Nowak", 20, 80.0, LocalDate.now(), null);

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
        assertNotEquals(a, null);
        assertNotEquals(a, "SAME-ID");
    }

    @Test
    void courseRecordValidationAndDisplayLabel() {
        Course course = new Course(" CS101 ", " Intro to CS ", 6);
        assertEquals("CS101", course.courseCode());
        assertEquals("Intro to CS", course.courseName());
        assertEquals(6, course.credits());
        assertEquals("CS101 - Intro to CS (6 cr)", course.displayLabel());

        Course minimal = new Course("CS102", " ", null);
        assertEquals("CS102", minimal.displayLabel());

        assertThrows(IllegalArgumentException.class, () -> new Course("  ", "Name", 3));
        assertThrows(IllegalArgumentException.class, () -> new Course("CS103", "Name", -1));
    }
}
