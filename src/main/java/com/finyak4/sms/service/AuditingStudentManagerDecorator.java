package com.finyak4.sms.service;

import com.finyak4.sms.domain.Student;
import com.finyak4.sms.repository.StudentManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Concrete {@link StudentManagerDecorator} that records timestamped audit entries and
 * execution durations for every repository operation, optionally forwarding them to a
 * live sink (such as the GUI log text area).
 */
public class AuditingStudentManagerDecorator extends StudentManagerDecorator {

    /** Thread-safe in-memory history of recorded audit log lines. */
    private final List<String> auditLog = new CopyOnWriteArrayList<>();

    /** Optional real-time consumer notified on every audit entry. */
    private final Consumer<String> liveSink;

    /**
     * Creates an auditing decorator with no external live sink.
     *
     * @param delegate the underlying {@link StudentManager}
     */
    public AuditingStudentManagerDecorator(StudentManager delegate) {
        this(delegate, null);
    }

    /**
     * Creates an auditing decorator that also forwards every entry to {@code liveSink}.
     *
     * @param delegate the underlying {@link StudentManager}
     * @param liveSink optional consumer receiving formatted log lines, or {@code null}
     */
    public AuditingStudentManagerDecorator(StudentManager delegate, Consumer<String> liveSink) {
        super(delegate);
        this.liveSink = liveSink;
    }

    /**
     * Returns an immutable snapshot of all recorded audit log entries.
     *
     * @return the audit log lines in chronological order
     */
    public List<String> getAuditLog() {
        return List.copyOf(auditLog);
    }

    @Override
    public void addStudent(Student student) {
        long start = System.nanoTime();
        super.addStudent(student);
        record("ADD student " + student.getStudentID(), start);
    }

    @Override
    public void removeStudent(String studentID) {
        long start = System.nanoTime();
        super.removeStudent(studentID);
        record("REMOVE student " + studentID, start);
    }

    @Override
    public void updateStudent(String studentID, Student updatedStudent) {
        long start = System.nanoTime();
        super.updateStudent(studentID, updatedStudent);
        record("UPDATE student " + studentID, start);
    }

    @Override
    public ArrayList<Student> displayAllStudents() {
        long start = System.nanoTime();
        ArrayList<Student> result = super.displayAllStudents();
        record("LIST all students (" + result.size() + " rows)", start);
        return result;
    }

    @Override
    public ArrayList<Student> displayAllStudents(Comparator<Student> comparator) {
        long start = System.nanoTime();
        ArrayList<Student> result = super.displayAllStudents(comparator);
        record("LIST sorted students (" + result.size() + " rows)", start);
        return result;
    }

    @Override
    public double calculateAverageGrade() {
        long start = System.nanoTime();
        double avg = super.calculateAverageGrade();
        record(String.format("CALCULATE average grade = %.2f", avg), start);
        return avg;
    }

    @Override
    public ArrayList<Student> searchStudents(String query) {
        long start = System.nanoTime();
        ArrayList<Student> result = super.searchStudents(query);
        record("SEARCH '" + query + "' (" + result.size() + " matches)", start);
        return result;
    }

    @Override
    public void exportStudentsToCSV(String filePath) {
        long start = System.nanoTime();
        super.exportStudentsToCSV(filePath);
        record("EXPORT CSV -> " + filePath, start);
    }

    @Override
    public void importStudentsFromCSV(String filePath) {
        long start = System.nanoTime();
        super.importStudentsFromCSV(filePath);
        record("IMPORT CSV <- " + filePath, start);
    }

    /**
     * Formats, stores, and forwards a single timestamped audit entry.
     *
     * @param action    short description of the completed action
     * @param startNano {@link System#nanoTime()} captured before execution
     */
    private void record(String action, long startNano) {
        double elapsedMs = (System.nanoTime() - startNano) / 1_000_000.0;
        String entry = String.format("[%s] %s (%.2f ms)", Instant.now(), action, elapsedMs);
        auditLog.add(entry);
        if (liveSink != null) {
            liveSink.accept(entry);
        }
    }
}
