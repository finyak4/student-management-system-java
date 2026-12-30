package com.finyak4.sms.service;

/**
 * Observer interface implemented by presentation components (such as tables, average-grade
 * labels, charts, and log panels) to react to student data changes.
 */
@FunctionalInterface
public interface StudentChangeListener {

    /**
     * Invoked when student or course data has changed.
     *
     * @param event the event describing the change
     */
    void onStudentDataChanged(StudentChangeEvent event);
}
