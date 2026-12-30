package com.finyak4.sms.service;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable event published by {@link StudentService} whenever student or
 * course data
 * changes, enabling UI panels (tables, charts, log panes) to update reactively
 * (Observer design pattern).
 *
 * @param type      the category of change
 * @param studentID the affected student ID, or {@code null} for bulk/course
 *                  events
 * @param message   a human-readable summary suitable for status bars and log
 *                  panes
 * @param timestamp the UTC instant when the event occurred
 */
public record StudentChangeEvent(EventType type, String studentID, String message, Instant timestamp) {

    /**
     * Categories of observable data changes.
     */
    public enum EventType {
        /** A new student was added. */
        ADDED,
        /** An existing student was updated. */
        UPDATED,
        /** A student was removed. */
        REMOVED,
        /** Students were imported from CSV. */
        IMPORTED,
        /** A course or per-course enrollment grade was updated. */
        COURSE_UPDATED,
        /** A manual refresh was requested. */
        REFRESHED
    }

    /**
     * Validates the event fields.
     *
     * @throws NullPointerException if {@code type}, {@code message}, or
     *                              {@code timestamp} is null
     */
    public StudentChangeEvent {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(message, "message must not be null");
        Objects.requireNonNull(timestamp, "timestamp must not be null");
    }

    /**
     * Convenience factory that stamps the event with {@link Instant#now()}.
     *
     * @param type      the event type
     * @param studentID the affected student ID, or {@code null}
     * @param message   the event summary
     * @return the newly created event
     */
    public static StudentChangeEvent now(EventType type, String studentID, String message) {
        return new StudentChangeEvent(type, studentID, message, Instant.now());
    }
}