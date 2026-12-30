# Student Management System (Java)

A modular, layered Java Student Management System backed by JDBC and SQLite (with built-in dialect support for MySQL and PostgreSQL), comprehensive exception handling, design patterns (Singleton, Factory, Observer, Decorator), and a JUnit 5 test suite — ready for the Swing GUI layer.

## Project Structure

```text
src/
├── main/java/com/finyak4/sms/
│   ├── domain/
│   │   ├── Course.java                        # Immutable Course record
│   │   └── Student.java                       # Validated Student domain model
│   ├── exception/
│   │   ├── StudentManagementException.java    # Root unchecked application exception
│   │   ├── ValidationException.java           # Base input validation exception
│   │   ├── InvalidAgeException.java
│   │   ├── InvalidGradeException.java
│   │   ├── InvalidNameException.java
│   │   ├── DuplicateStudentException.java     # Logical error: duplicate studentID
│   │   ├── StudentNotFoundException.java      # Logical error: missing studentID
│   │   ├── CsvTransferException.java          # CSV I/O, parse, or conflict error
│   │   └── GlobalExceptionHandler.java        # JVM-wide UncaughtExceptionHandler
│   ├── database/
│   │   ├── ConnectionFactory.java             # Thread-safe JDBC connection abstraction
│   │   ├── DatabaseConfig.java                # Immutable connection & pool settings
│   │   ├── DatabaseDialect.java               # Vendor abstraction (SQLite, MySQL, PostgreSQL)
│   │   ├── DatabaseException.java             # Persistence exception wrapping SQLException
│   │   ├── Migration.java                     # Versioned, forward-only schema migration
│   │   ├── PooledConnectionFactory.java       # Bounded, semaphore-backed JDBC pool
│   │   ├── SchemaMigrations.java              # Ordered schema history (V1–V4)
│   │   └── SchemaMigrator.java                # Transactional migration runner
│   ├── repository/
│   │   ├── StudentManager.java                # Repository contract
│   │   └── StudentManagerImpl.java            # Thread-safe singleton JDBC implementation
│   └── service/
│       ├── StudentFactory.java                # Factory pattern (domain & GUI form parsing)
│       ├── StudentChangeEvent.java            # Observer event payload
│       ├── StudentChangeListener.java         # Observer interface for GUI updates
│       ├── StudentManagerDecorator.java       # Abstract Decorator base
│       ├── AuditingStudentManagerDecorator.java # Timestamped audit/timing Decorator
│       ├── StudentService.java                # ReadWriteLock service + GUI analytics
│       └── SampleDataSeeder.java              # Idempotent demo data seeder
└── test/java/com/finyak4/sms/
    ├── domain/StudentTest.java
    ├── database/DatabaseInfrastructureTest.java
    ├── repository/StudentManagerImplTest.java
    └── service/ServiceLayerTest.java
```

## Prerequisites & Dependencies

- **Java:** JDK 25 (`maven.compiler.source` / `target` = `25`)
- **Build tool:** Apache Maven 3.9+
- **Dependencies (`pom.xml`):**
  - `org.xerial:sqlite-jdbc:3.45.3.0` — SQLite JDBC driver (default)
  - `org.junit.jupiter:junit-jupiter:5.10.2` — JUnit 5 (test scope)
  - `org.jfree:jfreechart:1.5.4` — Charting library (for GUI grade charts)

## Building, Testing & Generating Javadoc

```bash
# Compile
mvn compile

# Run the full JUnit 5 test suite
mvn test

# Generate API Javadoc
mvn javadoc:javadoc
```

---

## Database Connectivity

### Architecture Overview

1. **Thread-Safe Connection Pooling (`ConnectionFactory` / `PooledConnectionFactory`):**
   - `StudentManagerImpl` borrows connections from a `ConnectionFactory` (never calling `DriverManager` directly).
   - `PooledConnectionFactory` bounds concurrent connections with a fair `Semaphore`, validates idle connections with `Connection.isValid(2)`, wraps physical connections in a dynamic `Proxy` whose `close()` rolls back uncommitted work and returns the connection to the pool, and enforces a single shared connection for in-memory SQLite databases (`:memory:` / `mode=memory`).
   - All JDBC resources use `try-with-resources`; a JVM shutdown hook (`sms-database-shutdown`) and `StudentManagerImpl.shutdown()` guarantee graceful closure.

2. **Database Portability (`DatabaseDialect` & `DatabaseConfig`):**
   - Supported JDBC URL prefixes:
     - `jdbc:sqlite:` (default: `jdbc:sqlite:students.db`) — enables `PRAGMA foreign_keys = ON`, `PRAGMA journal_mode = WAL`, and `PRAGMA busy_timeout = 5000`; stores `LocalDate` as ISO-8601 text.
     - `jdbc:mysql:` (MySQL 8.0.16+) — uses `VARCHAR(255)` for indexed/keyed text columns and `INSERT IGNORE`.
     - `jdbc:postgresql:` (PostgreSQL 9.5+) — uses `TEXT` and `ON CONFLICT (...) DO NOTHING`.
   - Switch databases without recompiling via JVM system properties:

   ```bash
   java -Dsms.db.url=jdbc:postgresql://localhost:5432/sms \
        -Dsms.db.user=sms_user \
        -Dsms.db.password=secret \
        -Dsms.db.poolSize=8 \
        -cp ... com.finyak4.sms.Main
   ```

3. **Schema Versioning & Triggers (`SchemaMigrator` / `SchemaMigrations`):**
   - **V1:** Core tables (`students`, `courses`, `enrollments`) with `CHECK` constraints and `ON DELETE CASCADE`.
   - **V2:** Query optimization indexes (`idx_students_name`, `idx_students_grade`, `idx_enrollments_course`).
   - **V3:** Record `version` column on `students` (`DEFAULT 1`), incremented on every update to track changes without data loss.
   - **V4:** `grade_statistics_cache` table + SQLite `AFTER INSERT`, `AFTER UPDATE OF grade`, and `AFTER DELETE` triggers that automatically keep student count, grade sum, and average grade cached.

4. **Repository & Service Features Ready for GUI:**
   - **Parameterized CRUD & Batch Ops:** `addStudent`, `addStudents`, `updateStudent`, `updateStudentPartial`, `updateStudents`, `removeStudent`, `displayAllStudents`, `findStudentById`, `getStudentVersion`.
   - **Search & Analytics:** `searchStudents` (SQL `LIKE` across name, ID, and course with Levenshtein fuzzy-match fallback), `calculateAverageGrade` (Java streams + IQR outlier filtering + optional course/date-range filters), `getCachedAverageGrade`, `getWeightedGPA`, and `getGradeDistribution` (for JFreeChart).
   - **CSV Transfer:** RFC-4180 `exportStudentsToCSV` and validated, atomic `importStudentsFromCSV` using `try-with-resources`.
   - **Concurrency & Resilience:** `ReentrantReadWriteLock` in `StudentService`, SQLite write-transaction serialization, automatic transient-lock retry, and `GlobalExceptionHandler`.

---

### Database Schema (SQLite Reference DDL)

```sql
PRAGMA foreign_keys = ON;
PRAGMA journal_mode = WAL;

CREATE TABLE IF NOT EXISTS schema_version (
    version     INTEGER PRIMARY KEY,
    description TEXT NOT NULL,
    appliedOn   TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS students (
    studentID      TEXT PRIMARY KEY,
    name           TEXT NOT NULL,
    age            INTEGER NOT NULL CHECK (age >= 18 AND age <= 100),
    grade          REAL NOT NULL CHECK (grade >= 0.0 AND grade <= 100.0),
    enrollmentDate DATE NOT NULL,
    version        INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS courses (
    courseCode TEXT PRIMARY KEY,
    courseName TEXT,
    credits    INTEGER CHECK (credits IS NULL OR credits >= 0)
);

CREATE TABLE IF NOT EXISTS enrollments (
    studentID       TEXT NOT NULL,
    courseCode      TEXT NOT NULL,
    enrollmentGrade REAL CHECK (enrollmentGrade IS NULL
                                OR (enrollmentGrade >= 0.0 AND enrollmentGrade <= 100.0)),
    PRIMARY KEY (studentID, courseCode),
    FOREIGN KEY (studentID) REFERENCES students (studentID) ON DELETE CASCADE,
    FOREIGN KEY (courseCode) REFERENCES courses (courseCode) ON DELETE CASCADE
);

CREATE INDEX idx_students_name      ON students (name);
CREATE INDEX idx_students_grade     ON students (grade);
CREATE INDEX idx_enrollments_course ON enrollments (courseCode);

CREATE TABLE IF NOT EXISTS grade_statistics_cache (
    id           INTEGER PRIMARY KEY CHECK (id = 1),
    studentCount INTEGER NOT NULL DEFAULT 0,
    gradeSum     REAL NOT NULL DEFAULT 0.0,
    averageGrade REAL NOT NULL DEFAULT 0.0
);
```

### Backup & Restore Procedures (SQLite)

```bash
# Online binary backup
sqlite3 students.db ".backup 'students-backup.db'"

# Portable SQL dump
sqlite3 students.db .dump > students-backup.sql

# Restore from backup
cp students-backup.db students.db
# or:
sqlite3 students.db < students-backup.sql
```
