# Student Management System (Java)

A modular Java Student Management System backed by JDBC and SQLite (with built-in dialect support for MySQL and PostgreSQL).

## Project Structure (Completed Scope)

```text
src/main/java/com/finyak4/sms/
├── domain/
│   └── Student.java                  # Validated Student domain model
├── exception/
│   ├── InvalidAgeException.java
│   ├── InvalidGradeException.java
│   └── InvalidNameException.java
├── database/
│   ├── ConnectionFactory.java        # Thread-safe JDBC connection abstraction
│   ├── DatabaseConfig.java           # Immutable connection & pool settings
│   ├── DatabaseDialect.java          # Vendor abstraction (SQLite, MySQL, PostgreSQL)
│   ├── DatabaseException.java        # Unchecked persistence exception wrapper
│   ├── Migration.java                # Versioned, forward-only schema migration record
│   ├── PooledConnectionFactory.java  # Bounded, semaphore-backed JDBC connection pool
│   ├── SchemaMigrations.java         # Ordered schema history (V1 tables, V2 indexes)
│   └── SchemaMigrator.java           # Transactional migration runner & version tracker
└── repository/
    ├── StudentManager.java           # Repository contract
    └── StudentManagerImpl.java       # Thread-safe singleton JDBC implementation
```

## Prerequisites & Dependencies

- **Java:** JDK 25 (`maven.compiler.source` / `target` = `25`)
- **Build tool:** Apache Maven 3.9+
- **Dependencies (in `pom.xml`):**
  - `org.xerial:sqlite-jdbc:3.45.3.0` — SQLite JDBC driver (default)
  - `org.junit.jupiter:junit-jupiter:5.10.2` — JUnit 5 (test scope)
  - `org.jfree:jfreechart:1.5.4` — Charting library (for upcoming GUI stage)

## Building & Generating Javadoc

```bash
# Compile the project
mvn compile

# Generate API Javadoc (output in target/reports/apidocs or target/site/apidocs)
mvn javadoc:javadoc
```

---

## Database Connectivity

### Architecture Overview

1. **Thread-Safe Connection Pooling (`ConnectionFactory` / `PooledConnectionFactory`):**
   - `StudentManagerImpl` never calls `DriverManager` directly; it borrows connections from a `ConnectionFactory`.
   - `PooledConnectionFactory` bounds concurrent connections with a fair `Semaphore`, validates idle connections with `Connection.isValid(2)`, wraps physical connections in a dynamic `Proxy` whose `close()` rolls back any uncommitted transaction and returns the connection to the pool, and enforces a single shared connection for in-memory SQLite databases (`:memory:` / `mode=memory`).
   - All JDBC resources (`Connection`, `PreparedStatement`, `ResultSet`) are managed with `try-with-resources`.
   - A JVM shutdown hook (`sms-database-shutdown`) closes the pool on exit, and `StudentManagerImpl.shutdown()` supports explicit graceful shutdown.

2. **Database Portability (`DatabaseDialect` & `DatabaseConfig`):**
   - Supported JDBC URL prefixes:
     - `jdbc:sqlite:` (default: `jdbc:sqlite:students.db`) — enables `PRAGMA foreign_keys = ON`, `PRAGMA journal_mode = WAL`, and `PRAGMA busy_timeout = 5000` on every physical connection; stores `LocalDate` as ISO-8601 text.
     - `jdbc:mysql:` (MySQL 8.0.16+) — uses `VARCHAR(255)` for indexed/keyed text columns and `INSERT IGNORE`.
     - `jdbc:postgresql:` (PostgreSQL 9.5+) — uses `TEXT` and `ON CONFLICT (...) DO NOTHING`.
   - To migrate to MySQL or PostgreSQL, add the vendor's JDBC driver dependency to `pom.xml` and configure the connection via JVM system properties (no code changes required):

   ```bash
   java -Dsms.db.url=jdbc:postgresql://localhost:5432/sms \
        -Dsms.db.user=sms_user \
        -Dsms.db.password=secret \
        -Dsms.db.poolSize=8 \
        -cp ... com.finyak4.sms.Main
   ```

3. **Transactional Parameterized CRUD & Batch Operations (`StudentManagerImpl`):**
   - Every SQL statement uses `PreparedStatement` with bound `?` parameters to prevent SQL injection.
   - All writes execute atomically inside transactions with automatic rollback on failure.
   - Supported operations:
     - `addStudent(Student)` and `addStudents(Collection<Student>)` (JDBC batch insert)
     - `updateStudent(String, Student)` and `updateStudents(Collection<Student>)` (JDBC batch update + enrollment diff synchronization preserving existing `enrollmentGrade` values)
     - `removeStudent(String)` (cascades to `enrollments` via `ON DELETE CASCADE`)
     - `displayAllStudents()`, `displayAllStudents(Comparator<Student>)`, and `findStudentById(String)`
     - `saveCourse(String, String, Integer)`, `setEnrollmentGrade(String, String, Double)`, `getCourseCredits()`, and `getEnrollmentGrades(String)`
     - `getSchemaVersion()` and `shutdown()`

4. **Schema Versioning & Migrations (`SchemaMigrator` / `SchemaMigrations`):**
   - Applied versions are tracked in the `schema_version` table (`version`, `description`, `appliedOn`).
   - On initialization, `SchemaMigrator.migrate()` applies only pending migrations in ascending version order, each inside its own transaction.
   - Existing migrations are never edited; future schema changes are added as new `Migration` entries (V3, V4, ...) so existing databases upgrade without data loss.

---

### Database Schema (SQLite)

The schema is created automatically by `SchemaMigrator` on startup. The equivalent SQL DDL is shown below for reference and manual inspection:

```sql
PRAGMA foreign_keys = ON;

-- Schema version tracking
CREATE TABLE IF NOT EXISTS schema_version (
    version     INTEGER PRIMARY KEY,
    description TEXT NOT NULL,
    appliedOn   TEXT NOT NULL
);

-- V1: Core tables
CREATE TABLE IF NOT EXISTS students (
    studentID      TEXT PRIMARY KEY,
    name           TEXT NOT NULL,
    age            INTEGER NOT NULL CHECK (age >= 18 AND age <= 100),
    grade          REAL NOT NULL CHECK (grade >= 0.0 AND grade <= 100.0),
    enrollmentDate DATE NOT NULL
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

-- V2: Query optimization indexes
-- (students.studentID, courses.courseCode, and enrollments(studentID, courseCode)
--  are already indexed via their PRIMARY KEY constraints.)
CREATE INDEX idx_students_name      ON students (name);
CREATE INDEX idx_students_grade     ON students (grade);
CREATE INDEX idx_enrollments_course ON enrollments (courseCode);
```

### Sample Data Script

```sql
INSERT INTO courses (courseCode, courseName, credits) VALUES
    ('CS101', 'Introduction to Computer Science', 6),
    ('MATH201', 'Linear Algebra', 5),
    ('DB301', 'Relational Database Systems', 6);

INSERT INTO students (studentID, name, age, grade, enrollmentDate) VALUES
    ('STU-001', 'Anna Nowak-Kowalska', 21, 91.50, '2025-10-01'),
    ('STU-002', 'Jan Kowalski', 23, 84.25, '2024-10-01');

INSERT INTO enrollments (studentID, courseCode, enrollmentGrade) VALUES
    ('STU-001', 'CS101', 94.0),
    ('STU-001', 'DB301', 89.0),
    ('STU-002', 'CS101', 82.0),
    ('STU-002', 'MATH201', 86.5);
```

### Backup & Restore Procedures (SQLite)

- **Online backup (safe while the application is idle or closed):**
  ```bash
  sqlite3 students.db ".backup 'students-backup.db'"
  ```
- **SQL dump (portable across SQLite/MySQL/PostgreSQL with minor adjustments):**
  ```bash
  sqlite3 students.db .dump > students-backup.sql
  ```
- **Restore from backup:**
  ```bash
  # From binary backup
  cp students-backup.db students.db

  # Or from SQL dump
  sqlite3 students.db < students-backup.sql
  ```
