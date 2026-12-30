package com.finyak4.sms.service;

import com.finyak4.sms.domain.Course;
import com.finyak4.sms.domain.Student;
import com.finyak4.sms.repository.StudentManagerImpl;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Application service layer bridging the repository ({@link StudentManagerImpl}) and the
 * presentation layer (Swing GUI / MVC controller).
 *
 * <p>Responsibilities:</p>
 * <ul>
 *     <li><b>Concurrency control</b>: coordinates multi-threaded reads and writes (e.g.,
 *         {@code SwingWorker} background tasks) using a fair {@link ReentrantReadWriteLock}.</li>
 *     <li><b>Observer notifications</b>: notifies registered {@link StudentChangeListener}s
 *         whenever data is mutated so tables, labels, and charts stay synchronized.</li>
 *     <li><b>GUI analytics helpers</b>: provides filtered average grades, weighted GPA lookup,
 *         and grade-bucket distribution data for charting (JFreeChart).</li>
 * </ul>
 */
public class StudentService {

    /** Logger for listener failures and service lifecycle. */
    private static final Logger LOGGER = Logger.getLogger(StudentService.class.getName());

    /** Backing JDBC repository. */
    private final StudentManagerImpl repository;

    /** Read/write lock allowing concurrent readers while serializing mutations. */
    private final ReadWriteLock lock = new ReentrantReadWriteLock(true);

    /** Registered UI/domain observers. */
    private final List<StudentChangeListener> listeners = new CopyOnWriteArrayList<>();

    /**
     * Creates a service backed by the given repository.
     *
     * @param repository the {@link StudentManagerImpl} instance
     * @throws NullPointerException if {@code repository} is null
     */
    public StudentService(StudentManagerImpl repository) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
    }

    /**
     * Registers a listener to receive {@link StudentChangeEvent} notifications.
     *
     * @param listener the listener to add (duplicates are ignored)
     * @throws NullPointerException if {@code listener} is null
     */
    public void addChangeListener(StudentChangeListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    /**
     * Unregisters a previously registered listener.
     *
     * @param listener the listener to remove
     */
    public void removeChangeListener(StudentChangeListener listener) {
        listeners.remove(listener);
    }

    /**
     * Adds a student and notifies all observers.
     *
     * @param student the student to add
     */
    public void addStudent(Student student) {
        lock.writeLock().lock();
        try {
            repository.addStudent(student);
        } finally {
            lock.writeLock().unlock();
        }
        fireEvent(StudentChangeEvent.now(
                StudentChangeEvent.EventType.ADDED,
                student.getStudentID(),
                "Added student " + student.getName() + " (" + student.getStudentID() + ")"));
    }

    /**
     * Removes a student by ID and notifies all observers.
     *
     * @param studentID the student ID to remove
     */
    public void removeStudent(String studentID) {
        lock.writeLock().lock();
        try {
            repository.removeStudent(studentID);
        } finally {
            lock.writeLock().unlock();
        }
        fireEvent(StudentChangeEvent.now(
                StudentChangeEvent.EventType.REMOVED,
                studentID,
                "Removed student " + studentID));
    }

    /**
     * Updates a student's full details and notifies all observers.
     *
     * @param studentID      the ID of the student to update
     * @param updatedStudent the replacement student data
     */
    public void updateStudent(String studentID, Student updatedStudent) {
        lock.writeLock().lock();
        try {
            repository.updateStudent(studentID, updatedStudent);
        } finally {
            lock.writeLock().unlock();
        }
        fireEvent(StudentChangeEvent.now(
                StudentChangeEvent.EventType.UPDATED,
                studentID,
                "Updated student " + updatedStudent.getName() + " (" + studentID + ")"));
    }

    /**
     * Partially updates an existing student (null arguments keep existing values) and
     * notifies all observers.
     *
     * @param studentID      the ID of the student to update
     * @param name           new name, or {@code null}
     * @param age            new age, or {@code null}
     * @param grade          new grade, or {@code null}
     * @param enrollmentDate new enrollment date, or {@code null}
     * @param courses        new course list, or {@code null}
     * @return the updated student
     */
    public Student updateStudentPartial(String studentID, String name, Integer age, Double grade,
                                        LocalDate enrollmentDate, List<String> courses) {
        Student updated;
        lock.writeLock().lock();
        try {
            updated = repository.updateStudentPartial(studentID, name, age, grade, enrollmentDate, courses);
        } finally {
            lock.writeLock().unlock();
        }
        fireEvent(StudentChangeEvent.now(
                StudentChangeEvent.EventType.UPDATED,
                studentID,
                "Partially updated student " + studentID));
        return updated;
    }

    /**
     * Retrieves all students in default sorted order.
     *
     * @return a sorted list of all students
     */
    public ArrayList<Student> getAllStudents() {
        lock.readLock().lock();
        try {
            return repository.displayAllStudents();
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Retrieves all students sorted by the given comparator.
     *
     * @param comparator the comparator defining sort order
     * @return a sorted list of all students
     */
    public ArrayList<Student> getAllStudents(Comparator<Student> comparator) {
        lock.readLock().lock();
        try {
            return repository.displayAllStudents(comparator);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Finds a single student by ID.
     *
     * @param studentID the student ID
     * @return an optional containing the student if found
     */
    public Optional<Student> findStudentById(String studentID) {
        lock.readLock().lock();
        try {
            return repository.findStudentById(studentID);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Searches students by name, ID, or course (SQL LIKE with fuzzy fallback).
     *
     * @param query the search term
     * @return matching students
     */
    public ArrayList<Student> searchStudents(String query) {
        lock.readLock().lock();
        try {
            return repository.searchStudents(query);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Computes the outlier-filtered average grade of all students.
     *
     * @return the average grade
     */
    public double calculateAverageGrade() {
        lock.readLock().lock();
        try {
            return repository.calculateAverageGrade();
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Computes the outlier-filtered average grade with optional course and date-range filters.
     *
     * @param courseCode optional course code filter
     * @param fromDate   optional inclusive start date
     * @param toDate     optional inclusive end date
     * @return the filtered average grade
     */
    public double calculateAverageGrade(String courseCode, LocalDate fromDate, LocalDate toDate) {
        lock.readLock().lock();
        try {
            return repository.calculateAverageGrade(courseCode, fromDate, toDate);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Returns the trigger-maintained raw average grade from the database cache.
     *
     * @return the cached average grade
     */
    public double getCachedAverageGrade() {
        lock.readLock().lock();
        try {
            return repository.getCachedAverageGrade();
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Exports all students to a CSV file.
     *
     * @param filePath the destination file path
     */
    public void exportToCsv(String filePath) {
        lock.readLock().lock();
        try {
            repository.exportStudentsToCSV(filePath);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Imports students from a CSV file and notifies all observers.
     *
     * @param filePath the source CSV file path
     */
    public void importFromCsv(String filePath) {
        lock.writeLock().lock();
        try {
            repository.importStudentsFromCSV(filePath);
        } finally {
            lock.writeLock().unlock();
        }
        fireEvent(StudentChangeEvent.now(
                StudentChangeEvent.EventType.IMPORTED,
                null,
                "Imported students from " + filePath));
    }

    /**
     * Returns all courses stored in the database.
     *
     * @return an immutable list of courses
     */
    public List<Course> getAllCourses() {
        lock.readLock().lock();
        try {
            return repository.getAllCourses();
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Creates or updates a course and notifies all observers.
     *
     * @param courseCode the course code
     * @param courseName the course name
     * @param credits    the credit weight
     */
    public void saveCourse(String courseCode, String courseName, Integer credits) {
        lock.writeLock().lock();
        try {
            repository.saveCourse(courseCode, courseName, credits);
        } finally {
            lock.writeLock().unlock();
        }
        fireEvent(StudentChangeEvent.now(
                StudentChangeEvent.EventType.COURSE_UPDATED,
                null,
                "Saved course " + courseCode));
    }

    /**
     * Sets a student's per-course enrollment grade and notifies all observers.
     *
     * @param studentID  the student ID
     * @param courseCode the course code
     * @param grade      the grade (0.0–100.0) or {@code null} to clear
     */
    public void setEnrollmentGrade(String studentID, String courseCode, Double grade) {
        lock.writeLock().lock();
        try {
            repository.setEnrollmentGrade(studentID, courseCode, grade);
        } finally {
            lock.writeLock().unlock();
        }
        fireEvent(StudentChangeEvent.now(
                StudentChangeEvent.EventType.COURSE_UPDATED,
                studentID,
                "Updated enrollment grade for " + studentID + " in " + courseCode));
    }

    /**
     * Computes a student's weighted GPA on the 6.0 scale using stored per-course grades
     * and course credit weights.
     *
     * @param studentID the student ID
     * @return the weighted GPA, or unweighted GPA if no per-course grades/credits match
     */
    public double getWeightedGPA(String studentID) {
        lock.readLock().lock();
        try {
            Student student = repository.findStudentById(studentID)
                    .orElseThrow(() -> new com.finyak4.sms.exception.StudentNotFoundException(studentID));
            Map<String, Double> grades = repository.getEnrollmentGrades(studentID);
            Map<String, Integer> credits = repository.getCourseCredits();
            return student.calculateGPA(grades, credits);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Groups all student grades into standard score buckets suitable for a JFreeChart
     * bar/histogram chart.
     *
     * @return an ordered map from bucket label (e.g., {@code "90-100"}) to student count
     */
    public Map<String, Long> getGradeDistribution() {
        List<Student> students = getAllStudents();
        Map<String, Long> buckets = new LinkedHashMap<>();
        buckets.put("0-59", students.stream().filter(s -> s.getGrade() < 60.0).count());
        buckets.put("60-69", students.stream().filter(s -> s.getGrade() >= 60.0 && s.getGrade() < 70.0).count());
        buckets.put("70-79", students.stream().filter(s -> s.getGrade() >= 70.0 && s.getGrade() < 80.0).count());
        buckets.put("80-89", students.stream().filter(s -> s.getGrade() >= 80.0 && s.getGrade() < 90.0).count());
        buckets.put("90-100", students.stream().filter(s -> s.getGrade() >= 90.0).count());
        return buckets;
    }

    /**
     * Notifies every registered listener, isolating any listener exceptions.
     *
     * @param event the event to broadcast
     */
    private void fireEvent(StudentChangeEvent event) {
        for (StudentChangeListener listener : listeners) {
            try {
                listener.onStudentDataChanged(event);
            } catch (RuntimeException e) {
                LOGGER.log(Level.WARNING, "StudentChangeListener threw an exception", e);
            }
        }
    }
}
