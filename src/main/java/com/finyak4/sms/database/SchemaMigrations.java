package com.finyak4.sms.database;

import java.util.List;

/**
 * The complete, ordered schema history of the Student Management System.
 *
 * <p>To change the schema, append a new {@link Migration} with the next version number to
 * {@link #all()}. Never modify a migration that has already been released: existing
 * databases have recorded it as applied and would not pick up the change.</p>
 *
 * <p>Schema overview (SQLite types shown; see {@link DatabaseDialect#getTextKeyType()}):</p>
 * <pre>
 * students    (studentID TEXT PK, name TEXT NOT NULL, age INTEGER 18..100,
 *              grade REAL 0..100, enrollmentDate DATE)
 * courses     (courseCode TEXT PK, courseName TEXT, credits INTEGER &gt;= 0)
 * enrollments (studentID FK -&gt; students ON DELETE CASCADE,
 *              courseCode FK -&gt; courses ON DELETE CASCADE,
 *              enrollmentGrade REAL 0..100, PK (studentID, courseCode))
 * </pre>
 */
public final class SchemaMigrations {

    /** Placeholder replaced by {@link DatabaseDialect#getTextKeyType()} in DDL templates. */
    private static final String TEXT = "{text}";

    /** Version 1: core tables {@code students}, {@code courses} and {@code enrollments}. */
    private static final Migration V1_INITIAL_SCHEMA = new Migration(1,
            "Create students, courses and enrollments tables",
            dialect -> render(dialect, List.of(
                    """
                    CREATE TABLE IF NOT EXISTS students (
                        studentID      {text} PRIMARY KEY,
                        name           {text} NOT NULL,
                        age            INTEGER NOT NULL CHECK (age >= 18 AND age <= 100),
                        grade          REAL NOT NULL CHECK (grade >= 0.0 AND grade <= 100.0),
                        enrollmentDate DATE NOT NULL
                    )""",
                    """
                    CREATE TABLE IF NOT EXISTS courses (
                        courseCode {text} PRIMARY KEY,
                        courseName {text},
                        credits    INTEGER CHECK (credits IS NULL OR credits >= 0)
                    )""",
                    """
                    CREATE TABLE IF NOT EXISTS enrollments (
                        studentID       {text} NOT NULL,
                        courseCode      {text} NOT NULL,
                        enrollmentGrade REAL CHECK (enrollmentGrade IS NULL
                                                    OR (enrollmentGrade >= 0.0 AND enrollmentGrade <= 100.0)),
                        PRIMARY KEY (studentID, courseCode),
                        FOREIGN KEY (studentID) REFERENCES students (studentID) ON DELETE CASCADE,
                        FOREIGN KEY (courseCode) REFERENCES courses (courseCode) ON DELETE CASCADE
                    )""")));

    /**
     * Version 2: indexes on frequently searched or sorted columns. {@code students.studentID}
     * and {@code enrollments(studentID, courseCode)} are already indexed by their primary keys.
     */
    private static final Migration V2_QUERY_INDEXES = new Migration(2,
            "Add indexes on frequently searched columns",
            dialect -> List.of(
                    "CREATE INDEX idx_students_name ON students (name)",
                    "CREATE INDEX idx_students_grade ON students (grade)",
                    "CREATE INDEX idx_enrollments_course ON enrollments (courseCode)"));

    /** Prevents instantiation of this constants holder. */
    private SchemaMigrations() {
    }

    /**
     * Returns all migrations of the application in ascending version order.
     *
     * @return an immutable list of migrations
     */
    public static List<Migration> all() {
        return List.of(V1_INITIAL_SCHEMA, V2_QUERY_INDEXES);
    }

    /**
     * Substitutes the dialect-specific text key type into DDL templates.
     *
     * @param dialect   the target dialect
     * @param templates DDL statements containing {@code {text}} placeholders
     * @return the rendered statements
     */
    private static List<String> render(DatabaseDialect dialect, List<String> templates) {
        return templates.stream()
                .map(sql -> sql.replace(TEXT, dialect.getTextKeyType()))
                .toList();
    }
}
