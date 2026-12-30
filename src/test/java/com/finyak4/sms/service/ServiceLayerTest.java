package com.finyak4.sms.service;

import com.finyak4.sms.domain.Student;
import com.finyak4.sms.exception.GlobalExceptionHandler;
import com.finyak4.sms.exception.InvalidAgeException;
import com.finyak4.sms.exception.InvalidGradeException;
import com.finyak4.sms.exception.ValidationException;
import com.finyak4.sms.repository.StudentManagerImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for the service layer, design patterns (Factory, Observer, Decorator),
 * {@link SampleDataSeeder}, and {@link GlobalExceptionHandler}.
 */
class ServiceLayerTest {

    private StudentManagerImpl repository;
    private StudentService service;

    @BeforeEach
    void setUp() {
        repository = StudentManagerImpl.getInstance("jdbc:sqlite::memory:");
        service = new StudentService(repository);
    }

    @AfterEach
    void tearDown() {
        if (repository != null) {
            repository.shutdown();
        }
    }

    @Test
    void studentFactoryCreatesFromFormInputAndValidates() {
        Student student = StudentFactory.fromFormInput(
                " ", "Anna Nowak", "21", "91,50", "2025-10-01", List.of("CS101"));
        assertNotNull(student.getStudentID());
        assertEquals(21, student.getAge());
        assertEquals(91.50, student.getGrade(), 1e-6);
        assertEquals(LocalDate.of(2025, 10, 1), student.getEnrollmentDate());

        assertThrows(InvalidAgeException.class,
                () -> StudentFactory.fromFormInput(null, "Anna", "abc", "80", "", null));
        assertThrows(InvalidGradeException.class,
                () -> StudentFactory.fromFormInput(null, "Anna", "20", "bad", "", null));
        assertThrows(ValidationException.class,
                () -> StudentFactory.fromFormInput(null, "Anna", "20", "80", "not-a-date", null));
    }

    @Test
    void studentServiceNotifiesObserversAndComputesAnalytics() {
        List<StudentChangeEvent> events = new ArrayList<>();
        StudentChangeListener listener = events::add;
        service.addChangeListener(listener);

        service.saveCourse("CS101", "Intro to CS", 6);
        Student s1 = StudentFactory.create("SVC-1", "Anna Nowak", 21, 95.0,
                LocalDate.of(2025, 10, 1), List.of("CS101"));
        Student s2 = StudentFactory.create("SVC-2", "Jan Kowalski", 22, 55.0,
                LocalDate.of(2025, 10, 1), List.of("CS101"));

        service.addStudent(s1);
        service.addStudent(s2);
        service.setEnrollmentGrade("SVC-1", "CS101", 100.0);
        service.updateStudentPartial("SVC-2", null, 23, null, null, null);

        assertEquals(6.0, service.getWeightedGPA("SVC-1"), 1e-6);

        Map<String, Long> dist = service.getGradeDistribution();
        assertEquals(1L, dist.get("0-59"));
        assertEquals(1L, dist.get("90-100"));

        service.removeStudent("SVC-2");
        assertEquals(1, service.getAllStudents().size());

        // Verify observer received COURSE_UPDATED, ADDED, ADDED, COURSE_UPDATED, UPDATED, REMOVED
        assertEquals(6, events.size());
        assertEquals(StudentChangeEvent.EventType.ADDED, events.get(1).type());
        assertEquals(StudentChangeEvent.EventType.REMOVED, events.get(5).type());

        service.removeChangeListener(listener);
        service.removeStudent("SVC-1");
        assertEquals(6, events.size());
    }

    @Test
    void auditingDecoratorRecordsOperationsAndForwardsToLiveSink() {
        List<String> sink = new ArrayList<>();
        AuditingStudentManagerDecorator decorated = new AuditingStudentManagerDecorator(repository, sink::add);

        Student st = StudentFactory.createBasic("Maria Zielinska", 20, 88.0);
        decorated.addStudent(st);
        assertEquals(1, decorated.displayAllStudents().size());
        assertEquals(1, decorated.searchStudents("Maria").size());
        assertEquals(88.0, decorated.calculateAverageGrade(), 1e-6);
        decorated.removeStudent(st.getStudentID());

        assertEquals(5, decorated.getAuditLog().size());
        assertEquals(5, sink.size());
        assertTrue(sink.get(0).contains("ADD student"));
        assertTrue(sink.get(4).contains("REMOVE student"));
    }

    @Test
    void sampleDataSeederIsIdempotent() {
        assertTrue(SampleDataSeeder.seedIfEmpty(repository));
        assertEquals(6, repository.displayAllStudents().size());
        assertEquals(5, repository.getAllCourses().size());

        // Second call must skip seeding
        assertFalse(SampleDataSeeder.seedIfEmpty(repository));
        assertEquals(6, repository.displayAllStudents().size());
    }

    @Test
    void globalExceptionHandlerInvokesCallback() {
        AtomicReference<Throwable> captured = new AtomicReference<>();
        GlobalExceptionHandler handler = new GlobalExceptionHandler((t, ex) -> captured.set(ex));
        RuntimeException boom = new RuntimeException("boom");

        handler.uncaughtException(Thread.currentThread(), boom);
        assertSame(boom, captured.get());
    }
}
