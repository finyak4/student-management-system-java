package com.finyak4.sms.service;

import com.finyak4.sms.domain.Student;
import com.finyak4.sms.repository.StudentManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Objects;

/**
 * Abstract base decorator for {@link StudentManager} (Decorator design pattern).
 *
 * <p>Subclasses wrap an existing {@code StudentManager} and extend its behavior (such as
 * auditing, metrics, or caching) without modifying {@code StudentManagerImpl}.</p>
 */
public abstract class StudentManagerDecorator implements StudentManager {

    /** The wrapped {@link StudentManager} delegate. */
    protected final StudentManager delegate;

    /**
     * Creates a decorator wrapping the given manager.
     *
     * @param delegate the underlying {@link StudentManager}
     * @throws NullPointerException if {@code delegate} is null
     */
    protected StudentManagerDecorator(StudentManager delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
    }

    @Override
    public void addStudent(Student student) {
        delegate.addStudent(student);
    }

    @Override
    public void removeStudent(String studentID) {
        delegate.removeStudent(studentID);
    }

    @Override
    public void updateStudent(String studentID, Student updatedStudent) {
        delegate.updateStudent(studentID, updatedStudent);
    }

    @Override
    public ArrayList<Student> displayAllStudents() {
        return delegate.displayAllStudents();
    }

    @Override
    public ArrayList<Student> displayAllStudents(Comparator<Student> comparator) {
        return delegate.displayAllStudents(comparator);
    }

    @Override
    public double calculateAverageGrade() {
        return delegate.calculateAverageGrade();
    }

    @Override
    public ArrayList<Student> searchStudents(String query) {
        return delegate.searchStudents(query);
    }

    @Override
    public void exportStudentsToCSV(String filePath) {
        delegate.exportStudentsToCSV(filePath);
    }

    @Override
    public void importStudentsFromCSV(String filePath) {
        delegate.importStudentsFromCSV(filePath);
    }
}
