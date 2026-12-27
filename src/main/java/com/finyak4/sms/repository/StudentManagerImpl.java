package com.finyak4.sms.repository;

import com.finyak4.sms.database.ConnectionFactory;
import com.finyak4.sms.database.DatabaseConfig;
import com.finyak4.sms.database.DatabaseDialect;
import com.finyak4.sms.database.DatabaseException;
import com.finyak4.sms.database.PooledConnectionFactory;
import com.finyak4.sms.database.SchemaMigrator;
import com.finyak4.sms.domain.Student;
import com.finyak4.sms.exception.InvalidAgeException;
import com.finyak4.sms.exception.InvalidGradeException;
import com.finyak4.sms.exception.InvalidNameException;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * JDBC-backed, thread-safe singleton implementation of {@link StudentManager}.
 *
 * <h2>Database connectivity</h2>
 * <ul>
 *     <li><b>Connections</b> are obtained from a thread-safe {@link ConnectionFactory}
 *         (by default a {@link PooledConnectionFactory}); this class never calls
 *         {@link java.sql.DriverManager} directly.</li>
 *     <li><b>Portability</b>: all vendor-specific SQL lives in {@link DatabaseDialect}, so the
 *         same code runs on SQLite (default), MySQL or PostgreSQL depending on the JDBC URL.</li>
 *     <li><b>Schema versioning</b>: on first use the schema is created/upgraded by
 *         {@link SchemaMigrator}, which applies only pending migrations and never drops data.</li>
 *     <li><b>Safety</b>: every statement is a {@link PreparedStatement} with bound parameters
 *         (no SQL injection); every write runs in a single transaction that is rolled back on
 *         failure; all JDBC resources are closed with try-with-resources.</li>
 *     <li><b>Efficiency</b>: multi-row writes (students, courses, enrollments) use JDBC batches,
 *         and frequently searched columns are indexed (see
 *         {@link com.finyak4.sms.database.SchemaMigrations}).</li>
 *     <li><b>Graceful shutdown</b>: a JVM shutdown hook closes the connection pool; it can also be
 *         closed explicitly with {@link #shutdown()}.</li>
 * </ul>
 *
 * <p>Obtain the instance with one of the {@code getInstance(...)} methods. The arguments are
 * only used by the call that creates the instance; later calls return the existing instance.</p>
 */
public class StudentManagerImpl implements StudentManager {

    /** Logger for operations, errors and timing information. */
    private static final Logger LOGGER = Logger.getLogger(StudentManagerImpl.class.getName());

    /** Default sort order: name (case-insensitive), then student ID as a tie-breaker. */
    private static final Comparator<Student> DEFAULT_ORDER =
            Comparator.comparing(Student::getName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(Student::getStudentID);

    /** Selects students joined with their enrolled course codes (one row per enrollment). */
    private static final String SELECT_STUDENTS_WITH_COURSES = """
            SELECT s.studentID, s.name, s.age, s.grade, s.enrollmentDate, e.courseCode
            FROM students s
            LEFT JOIN enrollments e ON e.studentID = s.studentID""";

    /** Ordering that groups rows per student and lists courses alphabetically. */
    private static final String ORDER_BY_STUDENT = " ORDER BY s.studentID, e.courseCode";

    /** Inserts a student row. */
    private static final String INSERT_STUDENT_SQL =
            "INSERT INTO students (studentID, name, age, grade, enrollmentDate) VALUES (?, ?, ?, ?, ?)";

    /** Updates all mutable columns of a student row. */
    private static final String UPDATE_STUDENT_SQL =
            "UPDATE students SET name = ?, age = ?, grade = ?, enrollmentDate = ? WHERE studentID = ?";

    /** Deletes a student row; enrollments are removed by {@code ON DELETE CASCADE}. */
    private static final String DELETE_STUDENT_SQL = "DELETE FROM students WHERE studentID = ?";

    /** Checks whether a student ID is already taken. */
    private static final String STUDENT_EXISTS_SQL = "SELECT 1 FROM students WHERE studentID = ?";

    /** Inserts an enrollment of a student in a course. */
    private static final String INSERT_ENROLLMENT_SQL =
            "INSERT INTO enrollments (studentID, courseCode) VALUES (?, ?)";

    /** Deletes an enrollment of a student in a course. */
    private static final String DELETE_ENROLLMENT_SQL =
            "DELETE FROM enrollments WHERE studentID = ? AND courseCode = ?";

    /** Lists the course codes a student is enrolled in. */
    private static final String SELECT_ENROLLED_COURSES_SQL =
            "SELECT courseCode FROM enrollments WHERE studentID = ?";

    /** Updates the descriptive columns of a course. */
    private static final String UPDATE_COURSE_SQL =
            "UPDATE courses SET courseName = ?, credits = ? WHERE courseCode = ?";

    /** Inserts a fully described course. */
    private static final String INSERT_COURSE_SQL =
            "INSERT INTO courses (courseCode, courseName, credits) VALUES (?, ?, ?)";

    /** Sets the grade a student obtained in one course. */
    private static final String UPDATE_ENROLLMENT_GRADE_SQL =
            "UPDATE enrollments SET enrollmentGrade = ? WHERE studentID = ? AND courseCode = ?";

    /** Lists the credit weights of all courses that have one. */
    private static final String SELECT_COURSE_CREDITS_SQL =
            "SELECT courseCode, credits FROM courses WHERE credits IS NOT NULL";

    /** Lists a student's per-course grades that have been recorded. */
    private static final String SELECT_ENROLLMENT_GRADES_SQL =
            "SELECT courseCode, enrollmentGrade FROM enrollments WHERE studentID = ? AND enrollmentGrade IS NOT NULL";

    /** The singleton instance; {@code volatile} for safe double-checked locking. */
    private static volatile StudentManagerImpl instance;

    /** Thread-safe source of database connections, owned (and closed) by this manager. */
    private final ConnectionFactory connectionFactory;

    /** SQL dialect of the connected database. */
    private final DatabaseDialect dialect;

    /** Dialect-specific statement inserting a course code unless it already exists. */
    private final String insertCourseIfAbsentSql;

    /** JVM shutdown hook that closes the connection factory. */
    private final Thread shutdownHook;

    /** Set once the connection factory has been closed. */
    private final AtomicBoolean shutDown = new AtomicBoolean(false);

    /**
     * Serializes write transactions on SQLite so concurrent writers never collide when
     * upgrading a deferred transaction from a read lock to a write lock ({@code SQLITE_BUSY}).
     */
    private final Object sqliteWriteLock = new Object();

    /**
     * Creates the manager, migrates the schema to the latest version and registers the
     * shutdown hook. Private to enforce the singleton pattern.
     *
     * @param connectionFactory the connection source; ownership is transferred to this manager
     * @throws DatabaseException if the schema cannot be initialised
     */
    private StudentManagerImpl(ConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
        this.dialect = connectionFactory.getDialect();
        this.insertCourseIfAbsentSql = dialect.insertIgnoreSql("courses", "courseCode", "courseCode");
        initializeDatabase();
        this.shutdownHook = new Thread(this::closeResources, "sms-database-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdownHook);
    }

    // ------------------------------------------------------------------------------------------
    // Singleton access and lifecycle
    // ------------------------------------------------------------------------------------------

    /**
     * Returns the singleton, creating it from the {@code sms.db.*} system properties
     * (default: SQLite file {@code students.db}) if it does not exist yet.
     *
     * @return the shared manager instance
     * @throws DatabaseException        if the database cannot be initialised
     * @throws IllegalArgumentException if a system property holds an invalid value
     * @see DatabaseConfig#fromSystemProperties()
     */
    public static StudentManagerImpl getInstance() {
        return getOrCreate(() -> new PooledConnectionFactory(DatabaseConfig.fromSystemProperties()));
    }

    /**
     * Returns the singleton, creating it for the given JDBC URL with default pool settings if
     * it does not exist yet.
     *
     * @param dbUrl the JDBC URL, e.g. {@code jdbc:sqlite:students.db}
     * @return the shared manager instance
     * @throws DatabaseException        if the database cannot be initialised
     * @throws IllegalArgumentException if the URL is blank or unsupported
     */
    public static StudentManagerImpl getInstance(String dbUrl) {
        return getOrCreate(() -> new PooledConnectionFactory(DatabaseConfig.of(dbUrl)));
    }

    /**
     * Returns the singleton, creating it from the given configuration if it does not exist yet.
     *
     * @param config the database configuration
     * @return the shared manager instance
     * @throws DatabaseException    if the database cannot be initialised
     * @throws NullPointerException if {@code config} is null
     */
    public static StudentManagerImpl getInstance(DatabaseConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        return getOrCreate(() -> new PooledConnectionFactory(config));
    }

    /**
     * Returns the singleton, creating it with the supplied connection factory if it does not
     * exist yet (useful for custom {@code DataSource}s or tests). If the instance is created,
     * the manager takes ownership of the factory and closes it on shutdown; otherwise the
     * factory is not used and remains the caller's responsibility.
     *
     * @param connectionFactory the connection factory to use
     * @return the shared manager instance
     * @throws DatabaseException    if the database cannot be initialised
     * @throws NullPointerException if {@code connectionFactory} is null
     */
    public static StudentManagerImpl getInstance(ConnectionFactory connectionFactory) {
        Objects.requireNonNull(connectionFactory, "connectionFactory must not be null");
        return getOrCreate(() -> connectionFactory);
    }

    /**
     * Thread-safe lazy initialisation using double-checked locking. If construction fails
     * the freshly created connection factory is closed again.
     *
     * @param factorySupplier creates the connection factory, invoked only if a new instance is needed
     * @return the shared manager instance
     */
    private static StudentManagerImpl getOrCreate(Supplier<ConnectionFactory> factorySupplier) {
        StudentManagerImpl result = instance;
        if (result == null) {
            synchronized (StudentManagerImpl.class) {
                result = instance;
                if (result == null) {
                    ConnectionFactory factory = factorySupplier.get();
                    try {
                        result = new StudentManagerImpl(factory);
                    } catch (RuntimeException e) {
                        factory.close();
                        throw e;
                    }
                    instance = result;
                }
            }
        }
        return result;
    }

    /**
     * Gracefully shuts the manager down: closes the connection pool, unregisters the
     * shutdown hook and clears the singleton so that a later {@code getInstance(...)} call
     * creates a fresh instance. Further calls on this instance fail with a
     * {@link DatabaseException}. Idempotent.
     */
    public void shutdown() {
        synchronized (StudentManagerImpl.class) {
            if (instance == this) {
                instance = null;
            }
        }
        try {
            Runtime.getRuntime().removeShutdownHook(shutdownHook);
        } catch (IllegalStateException e) {
            // The JVM is already shutting down; the hook itself will close the resources.
        }
        closeResources();
    }

    /**
     * Closes the connection factory exactly once. Used by {@link #shutdown()} and the JVM
     * shutdown hook.
     */
    private void closeResources() {
        if (shutDown.compareAndSet(false, true)) {
            connectionFactory.close();
            LOGGER.info("Student manager shut down; database connections closed.");
        }
    }

    /**
     * Creates or upgrades the schema (tables, constraints and indexes) to the latest version.
     *
     * @throws DatabaseException if a migration fails
     */
    private void initializeDatabase() {
        try {
            int version = new SchemaMigrator(connectionFactory).migrate();
            LOGGER.info(() -> "Database initialised (" + dialect + ", schema version " + version + ")");
        } catch (SQLException e) {
            LOGGER.log(Level.SEVERE, "Failed to initialize database schema", e);
            throw new DatabaseException("Failed to initialize database schema: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------------------------------
    // StudentManager: CRUD operations
    // ------------------------------------------------------------------------------------------

    /**
     * Adds a new student together with their course enrollments in one transaction. Course
     * codes that do not exist yet are inserted into {@code courses} automatically.
     *
     * @param student the student to add
     * @throws NullPointerException     if {@code student} is null
     * @throws IllegalArgumentException if a student with the same ID already exists
     * @throws DatabaseException        if a database error occurs (the transaction is rolled back)
     */
    @Override
    public void addStudent(Student student) {
        Objects.requireNonNull(student, "student must not be null");
        inTransaction("addStudent", connection -> {
            insertStudents(connection, List.of(student));
            return null;
        });
        LOGGER.info(() -> "Added student " + student.getStudentID());
    }

    /**
     * Adds several students in a single transaction using JDBC batch inserts. Either all
     * students are stored or none is.
     *
     * @param students the students to add; an empty collection is a no-op
     * @throws NullPointerException     if the collection or one of its elements is null
     * @throws IllegalArgumentException if an ID already exists or appears twice in the collection
     * @throws DatabaseException        if a database error occurs (the transaction is rolled back)
     */
    public void addStudents(Collection<Student> students) {
        Objects.requireNonNull(students, "students must not be null");
        if (students.isEmpty()) {
            return;
        }
        List<Student> batch = List.copyOf(students);
        inTransaction("addStudents", connection -> {
            insertStudents(connection, batch);
            return null;
        });
        LOGGER.info(() -> "Added " + batch.size() + " students in one batch");
    }

    /**
     * Removes a student. Their enrollments are deleted automatically through the
     * {@code ON DELETE CASCADE} foreign key; course records are kept.
     *
     * @param studentID the ID of the student to remove
     * @throws IllegalArgumentException if the ID is blank or no such student exists
     * @throws DatabaseException        if a database error occurs (the transaction is rolled back)
     */
    @Override
    public void removeStudent(String studentID) {
        String id = normalizeId(studentID);
        inTransaction("removeStudent", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(DELETE_STUDENT_SQL)) {
                statement.setString(1, id);
                if (statement.executeUpdate() == 0) {
                    throw new IllegalArgumentException("No student found with ID '" + id + "'.");
                }
            }
            return null;
        });
        LOGGER.info(() -> "Removed student " + id);
    }

    /**
     * Replaces the stored details of an existing student with those of {@code updatedStudent}
     * and synchronises enrollments: courses no longer listed are unenrolled, new courses are
     * enrolled, and unchanged enrollments keep their recorded {@code enrollmentGrade}. The ID
     * of {@code updatedStudent} is ignored; the record identified by {@code studentID} is updated.
     *
     * @param studentID      the ID of the student to update
     * @param updatedStudent the new values
     * @throws NullPointerException     if {@code updatedStudent} is null
     * @throws IllegalArgumentException if the ID is blank or no such student exists
     * @throws DatabaseException        if a database error occurs (the transaction is rolled back)
     */
    @Override
    public void updateStudent(String studentID, Student updatedStudent) {
        String id = normalizeId(studentID);
        Objects.requireNonNull(updatedStudent, "updatedStudent must not be null");
        inTransaction("updateStudent", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(UPDATE_STUDENT_SQL)) {
                statement.setString(1, updatedStudent.getName());
                statement.setInt(2, updatedStudent.getAge());
                statement.setDouble(3, updatedStudent.getGrade());
                dialect.setDate(statement, 4, updatedStudent.getEnrollmentDate());
                statement.setString(5, id);
                if (statement.executeUpdate() == 0) {
                    throw new IllegalArgumentException("No student found with ID '" + id + "'.");
                }
            }
            synchronizeEnrollments(connection, id, updatedStudent.getCourses());
            return null;
        });
        LOGGER.info(() -> "Updated student " + id);
    }

    /**
     * Updates several existing students and their course enrollments in a single transaction
     * using JDBC batch updates. Each student's own {@link Student#getStudentID()} identifies
     * the database row to update. Either all students are updated or none is.
     *
     * @param students the students with updated values; an empty collection is a no-op
     * @throws NullPointerException     if the collection or one of its elements is null
     * @throws IllegalArgumentException if any student does not exist in the database or if
     *                                  duplicate student IDs appear in the collection
     * @throws DatabaseException        if a database error occurs (the transaction is rolled back)
     */
    public void updateStudents(Collection<Student> students) {
        Objects.requireNonNull(students, "students must not be null");
        if (students.isEmpty()) {
            return;
        }
        List<Student> batch = List.copyOf(students);
        inTransaction("updateStudents", connection -> {
            Set<String> seenIds = new HashSet<>();
            for (Student student : batch) {
                String id = student.getStudentID();
                if (!seenIds.add(id)) {
                    throw new IllegalArgumentException("Duplicate student ID '" + id + "' in batch update.");
                }
                if (!studentExists(connection, id)) {
                    throw new IllegalArgumentException("No student found with ID '" + id + "'.");
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(UPDATE_STUDENT_SQL)) {
                for (Student student : batch) {
                    statement.setString(1, student.getName());
                    statement.setInt(2, student.getAge());
                    statement.setDouble(3, student.getGrade());
                    dialect.setDate(statement, 4, student.getEnrollmentDate());
                    statement.setString(5, student.getStudentID());
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            for (Student student : batch) {
                synchronizeEnrollments(connection, student.getStudentID(), student.getCourses());
            }
            return null;
        });
        LOGGER.info(() -> "Updated " + batch.size() + " students in one batch");
    }

    /**
     * Returns the current schema version recorded in the database.
     *
     * @return the applied schema version number
     * @throws DatabaseException if the version table cannot be queried
     */
    public int getSchemaVersion() {
        try {
            return new SchemaMigrator(connectionFactory).getCurrentVersion();
        } catch (SQLException e) {
            LOGGER.log(Level.SEVERE, "Failed to read database schema version", e);
            throw new DatabaseException("Failed to read database schema version: " + e.getMessage(), e);
        }
    }

    /**
     * Retrieves all students sorted by name (case-insensitive), then by ID.
     *
     * @return a new, mutable list of all students with their courses
     * @throws DatabaseException if a database error occurs or a stored record is invalid
     */
    @Override
    public ArrayList<Student> displayAllStudents() {
        return displayAllStudents(DEFAULT_ORDER);
    }

    /**
     * Retrieves all students sorted with the given comparator, e.g.
     * {@code Comparator.comparingDouble(Student::getGrade).reversed()}.
     *
     * @param comparator the sort order; {@code null} selects the default order (name, then ID)
     * @return a new, mutable list of all students with their courses
     * @throws DatabaseException if a database error occurs or a stored record is invalid
     */
    @Override
    public ArrayList<Student> displayAllStudents(Comparator<Student> comparator) {
        ArrayList<Student> students = withConnection("displayAllStudents", connection -> {
            try (PreparedStatement statement =
                         connection.prepareStatement(SELECT_STUDENTS_WITH_COURSES + ORDER_BY_STUDENT)) {
                return mapStudents(statement);
            }
        });
        students.sort(comparator != null ? comparator : DEFAULT_ORDER);
        return students;
    }

    /**
     * Looks up a single student by ID, including their courses.
     *
     * @param studentID the ID to look up
     * @return the student, or an empty {@code Optional} if no such student exists
     * @throws IllegalArgumentException if the ID is blank
     * @throws DatabaseException        if a database error occurs or the stored record is invalid
     */
    public Optional<Student> findStudentById(String studentID) {
        String id = normalizeId(studentID);
        ArrayList<Student> result = withConnection("findStudentById", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    SELECT_STUDENTS_WITH_COURSES + " WHERE s.studentID = ?" + ORDER_BY_STUDENT)) {
                statement.setString(1, id);
                return mapStudents(statement);
            }
        });
        return result.stream().findFirst();
    }

    // ------------------------------------------------------------------------------------------
    // Courses and per-course grades (courses / enrollments tables)
    // ------------------------------------------------------------------------------------------

    /**
     * Creates a course or updates the name and credits of an existing one.
     *
     * @param courseCode the course code (primary key)
     * @param courseName the descriptive course name, or {@code null}
     * @param credits    the credit weight (&ge; 0), or {@code null} if unknown
     * @throws IllegalArgumentException if the code is blank or the credits are negative
     * @throws DatabaseException        if a database error occurs (the transaction is rolled back)
     */
    public void saveCourse(String courseCode, String courseName, Integer credits) {
        if (courseCode == null || courseCode.isBlank()) {
            throw new IllegalArgumentException("Course code must not be null or blank.");
        }
        if (credits != null && credits < 0) {
            throw new IllegalArgumentException("Credits must not be negative, was " + credits);
        }
        String code = courseCode.trim();
        inTransaction("saveCourse", connection -> {
            int updated;
            try (PreparedStatement update = connection.prepareStatement(UPDATE_COURSE_SQL)) {
                setNullableString(update, 1, courseName);
                setNullableInteger(update, 2, credits);
                update.setString(3, code);
                updated = update.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement insert = connection.prepareStatement(INSERT_COURSE_SQL)) {
                    insert.setString(1, code);
                    setNullableString(insert, 2, courseName);
                    setNullableInteger(insert, 3, credits);
                    insert.executeUpdate();
                }
            }
            return null;
        });
        LOGGER.info(() -> "Saved course " + code);
    }

    /**
     * Records (or clears) the grade a student obtained in one of their enrolled courses.
     *
     * @param studentID  the student's ID
     * @param courseCode the course code
     * @param grade      the grade between 0.0 and 100.0, or {@code null} to clear it
     * @throws IllegalArgumentException if an argument is blank/out of range, or the student is
     *                                  not enrolled in the course
     * @throws DatabaseException        if a database error occurs (the transaction is rolled back)
     */
    public void setEnrollmentGrade(String studentID, String courseCode, Double grade) {
        String id = normalizeId(studentID);
        if (courseCode == null || courseCode.isBlank()) {
            throw new IllegalArgumentException("Course code must not be null or blank.");
        }
        if (grade != null && (grade.isNaN() || grade < 0.0 || grade > 100.0)) {
            throw new IllegalArgumentException("Enrollment grade must be between 0.0 and 100.0, was " + grade);
        }
        String code = courseCode.trim();
        inTransaction("setEnrollmentGrade", connection -> {
            try (PreparedStatement statement = connection.prepareStatement(UPDATE_ENROLLMENT_GRADE_SQL)) {
                if (grade == null) {
                    statement.setNull(1, Types.REAL);
                } else {
                    statement.setDouble(1, grade);
                }
                statement.setString(2, id);
                statement.setString(3, code);
                if (statement.executeUpdate() == 0) {
                    throw new IllegalArgumentException(
                            "Student '" + id + "' is not enrolled in course '" + code + "'.");
                }
            }
            return null;
        });
        LOGGER.info(() -> "Set grade of student " + id + " in course " + code);
    }

    /**
     * Returns the credit weight of every course that has one. Together with
     * {@link #getEnrollmentGrades(String)} this provides the inputs for
     * {@link Student#calculateGPA(Map, Map)}.
     *
     * @return a new map from course code to credits
     * @throws DatabaseException if a database error occurs
     */
    public Map<String, Integer> getCourseCredits() {
        return withConnection("getCourseCredits", connection -> {
            Map<String, Integer> credits = new HashMap<>();
            try (PreparedStatement statement = connection.prepareStatement(SELECT_COURSE_CREDITS_SQL);
                 ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    credits.put(resultSet.getString("courseCode"), resultSet.getInt("credits"));
                }
            }
            return credits;
        });
    }

    /**
     * Returns the recorded per-course grades of a student (courses without a grade are omitted).
     *
     * @param studentID the student's ID
     * @return a new map from course code to grade
     * @throws IllegalArgumentException if the ID is blank
     * @throws DatabaseException        if a database error occurs
     */
    public Map<String, Double> getEnrollmentGrades(String studentID) {
        String id = normalizeId(studentID);
        return withConnection("getEnrollmentGrades", connection -> {
            Map<String, Double> grades = new HashMap<>();
            try (PreparedStatement statement = connection.prepareStatement(SELECT_ENROLLMENT_GRADES_SQL)) {
                statement.setString(1, id);
                try (ResultSet resultSet = statement.executeQuery()) {
                    while (resultSet.next()) {
                        grades.put(resultSet.getString("courseCode"), resultSet.getDouble("enrollmentGrade"));
                    }
                }
            }
            return grades;
        });
    }

    // ------------------------------------------------------------------------------------------
    // Not yet implemented (outside the scope of the database connectivity requirement)
    // ------------------------------------------------------------------------------------------

    @Override
    public double calculateAverageGrade() {
        return 0;
    }

    @Override
    public ArrayList<Student> searchStudents(String query) {
        return null;
    }

    @Override
    public void exportStudentsToCSV(String filePath) {

    }

    @Override
    public void importStudentsFromCSV(String filePath) {

    }

    // ------------------------------------------------------------------------------------------
    // SQL helpers
    // ------------------------------------------------------------------------------------------

    /**
     * Inserts students, any missing course codes and the enrollments using batch statements.
     * Must be called inside a transaction.
     *
     * @param connection the transactional connection
     * @param students   the students to insert
     * @throws SQLException             if a statement fails
     * @throws IllegalArgumentException if an ID already exists or is duplicated in {@code students}
     */
    private void insertStudents(Connection connection, List<Student> students) throws SQLException {
        Set<String> seenIds = new HashSet<>();
        for (Student student : students) {
            String id = student.getStudentID();
            if (!seenIds.add(id) || studentExists(connection, id)) {
                throw new IllegalArgumentException("A student with ID '" + id + "' already exists.");
            }
        }

        try (PreparedStatement statement = connection.prepareStatement(INSERT_STUDENT_SQL)) {
            for (Student student : students) {
                statement.setString(1, student.getStudentID());
                statement.setString(2, student.getName());
                statement.setInt(3, student.getAge());
                statement.setDouble(4, student.getGrade());
                dialect.setDate(statement, 5, student.getEnrollmentDate());
                statement.addBatch();
            }
            statement.executeBatch();
        }

        Map<String, Collection<String>> coursesByStudent = new LinkedHashMap<>();
        for (Student student : students) {
            coursesByStudent.put(student.getStudentID(), student.getCourses());
        }
        insertEnrollments(connection, coursesByStudent);
    }

    /**
     * Brings a student's enrollments in line with the desired course list, touching only the
     * rows that actually change. Must be called inside a transaction.
     *
     * @param connection     the transactional connection
     * @param studentID      the student's ID
     * @param desiredCourses the complete list of courses the student should be enrolled in
     * @throws SQLException if a statement fails
     */
    private void synchronizeEnrollments(Connection connection, String studentID,
                                        List<String> desiredCourses) throws SQLException {
        Set<String> current = new LinkedHashSet<>();
        try (PreparedStatement statement = connection.prepareStatement(SELECT_ENROLLED_COURSES_SQL)) {
            statement.setString(1, studentID);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    current.add(resultSet.getString("courseCode"));
                }
            }
        }
        Set<String> desired = new LinkedHashSet<>(desiredCourses);
        List<String> toRemove = current.stream().filter(code -> !desired.contains(code)).toList();
        List<String> toAdd = desired.stream().filter(code -> !current.contains(code)).toList();

        if (!toRemove.isEmpty()) {
            try (PreparedStatement statement = connection.prepareStatement(DELETE_ENROLLMENT_SQL)) {
                for (String code : toRemove) {
                    statement.setString(1, studentID);
                    statement.setString(2, code);
                    statement.addBatch();
                }
                statement.executeBatch();
            }
        }
        insertEnrollments(connection, Map.of(studentID, toAdd));
    }

    /**
     * Inserts enrollments in one batch, first creating any course codes that do not exist yet.
     *
     * @param connection       the transactional connection
     * @param coursesByStudent course codes to enroll, keyed by student ID
     * @throws SQLException if a statement fails
     */
    private void insertEnrollments(Connection connection,
                                   Map<String, ? extends Collection<String>> coursesByStudent) throws SQLException {
        Set<String> allCourses = new LinkedHashSet<>();
        coursesByStudent.values().forEach(allCourses::addAll);
        if (allCourses.isEmpty()) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(insertCourseIfAbsentSql)) {
            for (String code : allCourses) {
                statement.setString(1, code);
                statement.addBatch();
            }
            statement.executeBatch();
        }
        try (PreparedStatement statement = connection.prepareStatement(INSERT_ENROLLMENT_SQL)) {
            for (Map.Entry<String, ? extends Collection<String>> entry : coursesByStudent.entrySet()) {
                for (String code : entry.getValue()) {
                    statement.setString(1, entry.getKey());
                    statement.setString(2, code);
                    statement.addBatch();
                }
            }
            statement.executeBatch();
        }
    }

    /**
     * Checks whether a student ID is already stored.
     *
     * @param connection the connection to use
     * @param studentID  the ID to check
     * @return {@code true} if a student with this ID exists
     * @throws SQLException if the query fails
     */
    private static boolean studentExists(Connection connection, String studentID) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(STUDENT_EXISTS_SQL)) {
            statement.setString(1, studentID);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    /**
     * Executes a student query (based on {@link #SELECT_STUDENTS_WITH_COURSES}) and assembles one
     * {@link Student} per student ID from the joined rows.
     *
     * @param statement the prepared query with all parameters bound
     * @return the students in result order
     * @throws SQLException      if the query fails
     * @throws DatabaseException if a stored record violates the {@link Student} validation rules
     */
    private ArrayList<Student> mapStudents(PreparedStatement statement) throws SQLException {
        Map<String, StudentRow> rows = new LinkedHashMap<>();
        try (ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                String id = resultSet.getString("studentID");
                StudentRow row = rows.get(id);
                if (row == null) {
                    row = new StudentRow(id,
                            resultSet.getString("name"),
                            resultSet.getInt("age"),
                            resultSet.getDouble("grade"),
                            dialect.getDate(resultSet, "enrollmentDate"),
                            new ArrayList<>());
                    rows.put(id, row);
                }
                String courseCode = resultSet.getString("courseCode");
                if (courseCode != null) {
                    row.courses().add(courseCode);
                }
            }
        }
        ArrayList<Student> students = new ArrayList<>(rows.size());
        for (StudentRow row : rows.values()) {
            students.add(row.toStudent());
        }
        return students;
    }

    /**
     * Binds a string parameter, using SQL {@code NULL} for {@code null}.
     *
     * @param statement the prepared statement
     * @param index     the 1-based parameter index
     * @param value     the value, possibly {@code null}
     * @throws SQLException if the value cannot be bound
     */
    private static void setNullableString(PreparedStatement statement, int index, String value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.VARCHAR);
        } else {
            statement.setString(index, value);
        }
    }

    /**
     * Binds an integer parameter, using SQL {@code NULL} for {@code null}.
     *
     * @param statement the prepared statement
     * @param index     the 1-based parameter index
     * @param value     the value, possibly {@code null}
     * @throws SQLException if the value cannot be bound
     */
    private static void setNullableInteger(PreparedStatement statement, int index, Integer value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }

    /**
     * Validates and trims a student ID argument.
     *
     * @param studentID the raw ID
     * @return the trimmed ID
     * @throws IllegalArgumentException if the ID is null or blank
     */
    private static String normalizeId(String studentID) {
        if (studentID == null || studentID.isBlank()) {
            throw new IllegalArgumentException("Student ID must not be null or blank.");
        }
        return studentID.trim();
    }

    // ------------------------------------------------------------------------------------------
    // Connection / transaction template
    // ------------------------------------------------------------------------------------------

    /**
     * Unit of JDBC work executed with a borrowed connection.
     *
     * @param <T> the result type
     */
    @FunctionalInterface
    private interface SqlWork<T> {

        /**
         * Performs the work.
         *
         * @param connection the borrowed connection; must not be closed by the work
         * @return the result
         * @throws SQLException if a database error occurs
         */
        T execute(Connection connection) throws SQLException;
    }

    /**
     * Borrows a connection, runs the work in auto-commit mode, returns the connection to the
     * pool, and logs the duration. {@link SQLException}s are logged and wrapped in a
     * {@link DatabaseException}; runtime exceptions propagate unchanged.
     *
     * @param operation the operation name used in log messages
     * @param work      the work to execute
     * @param <T>       the result type
     * @return the work's result
     * @throws DatabaseException if a database error occurs
     */
    private <T> T withConnection(String operation, SqlWork<T> work) {
        long start = System.nanoTime();
        try (Connection connection = connectionFactory.getConnection()) {
            return work.execute(connection);
        } catch (SQLException e) {
            LOGGER.log(Level.SEVERE, "Database operation '" + operation + "' failed", e);
            throw new DatabaseException("Database operation '" + operation + "' failed: " + e.getMessage(), e);
        } finally {
            LOGGER.fine(() -> String.format("%s took %.2f ms", operation, (System.nanoTime() - start) / 1_000_000.0));
        }
    }

    /**
     * Like {@link #withConnection(String, SqlWork)}, but runs the work in a single transaction:
     * it is committed if the work completes normally and rolled back if it throws.
     *
     * @param operation the operation name used in log messages
     * @param work      the work to execute atomically
     * @param <T>       the result type
     * @return the work's result
     * @throws DatabaseException if a database error occurs
     */
    private <T> T inTransaction(String operation, SqlWork<T> work) {
        if (dialect == DatabaseDialect.SQLITE) {
            synchronized (sqliteWriteLock) {
                return executeTransaction(operation, work);
            }
        }
        return executeTransaction(operation, work);
    }

    /**
     * Runs the given unit of work inside a single JDBC transaction.
     *
     * @param operation the operation name used in log messages
     * @param work      the work to execute atomically
     * @param <T>       the result type
     * @return the work's result
     * @throws DatabaseException if a database error occurs
     */
    private <T> T executeTransaction(String operation, SqlWork<T> work) {
        return withConnection(operation, connection -> {
            connection.setAutoCommit(false);
            try {
                T result = work.execute(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                if (e instanceof RuntimeException) {
                    LOGGER.warning(() -> "Operation '" + operation + "' rolled back: " + e.getMessage());
                }
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    e.addSuppressed(rollbackFailure);
                }
                throw e;
            }
        });
    }

    /**
     * Raw column values of one student, collected while iterating over joined rows.
     *
     * @param studentID      the student ID
     * @param name           the name
     * @param age            the age
     * @param grade          the overall grade
     * @param enrollmentDate the enrollment date
     * @param courses        the enrolled course codes (mutable, filled during iteration)
     */
    private record StudentRow(String studentID, String name, int age, double grade,
                              LocalDate enrollmentDate, ArrayList<String> courses) {

        /**
         * Converts the row into a validated domain object.
         *
         * @return the student
         * @throws DatabaseException if the stored values violate the {@link Student} validation rules
         */
        Student toStudent() {
            try {
                return new Student(studentID, name, age, grade, enrollmentDate, courses);
            } catch (InvalidNameException | InvalidAgeException | InvalidGradeException e) {
                throw new DatabaseException("Stored record for student '" + studentID
                        + "' is invalid: " + e.getMessage(), e);
            }
        }
    }
}
