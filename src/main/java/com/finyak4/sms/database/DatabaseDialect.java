package com.finyak4.sms.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.util.Locale;

/**
 * Encapsulates the differences between the relational databases supported by the
 * Student Management System.
 *
 * <p>SQLite is the default (and the only driver shipped in {@code pom.xml}), but every
 * piece of vendor-specific SQL or JDBC behaviour is isolated here so that the application
 * can be migrated to MySQL or PostgreSQL by changing only the JDBC URL and adding the
 * corresponding driver dependency. The rest of the persistence code uses portable,
 * parameterized SQL.</p>
 *
 * <p>The dialect covers:</p>
 * <ul>
 *     <li>the column type used for indexed/keyed text columns,</li>
 *     <li>per-connection initialisation (e.g. enabling foreign keys in SQLite),</li>
 *     <li>"insert if absent" statements,</li>
 *     <li>binding and reading {@link LocalDate} values,</li>
 *     <li>detection of in-memory databases.</li>
 * </ul>
 */
public enum DatabaseDialect {

    /**
     * SQLite via the Xerial {@code sqlite-jdbc} driver. Dates are stored as ISO-8601
     * text ({@code yyyy-MM-dd}), which is the SQLite convention for {@code DATE} columns.
     */
    SQLITE("jdbc:sqlite:", "TEXT") {
        @Override
        public void configureConnection(Connection connection) throws SQLException {
            try (Statement statement = connection.createStatement()) {
                // Foreign keys (and therefore ON DELETE CASCADE) are disabled by default in SQLite.
                statement.execute("PRAGMA foreign_keys = ON");
                // Allow concurrent reads alongside writes on file-backed databases.
                statement.execute("PRAGMA journal_mode = WAL");
                // Wait instead of failing immediately when another connection holds a write lock.
                statement.execute("PRAGMA busy_timeout = " + SQLITE_BUSY_TIMEOUT_MILLIS);
            }
        }

        @Override
        public void setDate(PreparedStatement statement, int index, LocalDate date) throws SQLException {
            if (date == null) {
                statement.setNull(index, Types.VARCHAR);
            } else {
                statement.setString(index, date.toString());
            }
        }

        @Override
        public LocalDate getDate(ResultSet resultSet, String column) throws SQLException {
            String value = resultSet.getString(column);
            return value == null ? null : LocalDate.parse(value);
        }

        @Override
        public boolean isInMemory(String url) {
            String lower = url.toLowerCase(Locale.ROOT);
            return lower.equals("jdbc:sqlite:")
                    || lower.contains(":memory:")
                    || lower.contains("mode=memory");
        }
    },

    /**
     * MySQL 8.0.16+ (required for enforced {@code CHECK} constraints). Requires the
     * {@code com.mysql:mysql-connector-j} driver on the classpath. Keyed text columns use
     * {@code VARCHAR(255)} because MySQL cannot index unbounded {@code TEXT} columns.
     */
    MYSQL("jdbc:mysql:", "VARCHAR(255)") {
        @Override
        public String insertIgnoreSql(String table, String conflictColumn, String... columns) {
            return "INSERT IGNORE INTO " + table + " (" + String.join(", ", columns) + ") VALUES ("
                    + placeholders(columns.length) + ")";
        }
    },

    /**
     * PostgreSQL 9.5+ (required for {@code ON CONFLICT}). Requires the
     * {@code org.postgresql:postgresql} driver on the classpath.
     */
    POSTGRESQL("jdbc:postgresql:", "TEXT");

    /** Milliseconds SQLite waits for a lock before reporting {@code SQLITE_BUSY}. */
    private static final int SQLITE_BUSY_TIMEOUT_MILLIS = 5_000;

    /** JDBC URL prefix used to detect this dialect. */
    private final String urlPrefix;

    /** Column type used for primary-key, foreign-key and indexed text columns. */
    private final String textKeyType;

    /**
     * Creates a dialect constant.
     *
     * @param urlPrefix   the JDBC URL prefix identifying the database vendor
     * @param textKeyType the SQL type to use for keyed/indexed text columns
     */
    DatabaseDialect(String urlPrefix, String textKeyType) {
        this.urlPrefix = urlPrefix;
        this.textKeyType = textKeyType;
    }

    /**
     * Resolves the dialect matching the given JDBC URL.
     *
     * @param url the JDBC URL, e.g. {@code jdbc:sqlite:students.db}
     * @return the matching dialect
     * @throws IllegalArgumentException if the URL is null, blank, or belongs to an unsupported database
     */
    public static DatabaseDialect fromUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("JDBC URL must not be null or blank.");
        }
        String lower = url.trim().toLowerCase(Locale.ROOT);
        for (DatabaseDialect dialect : values()) {
            if (lower.startsWith(dialect.urlPrefix)) {
                return dialect;
            }
        }
        throw new IllegalArgumentException("Unsupported JDBC URL: '" + url
                + "'. Supported prefixes: jdbc:sqlite:, jdbc:mysql:, jdbc:postgresql:");
    }

    /**
     * Returns the SQL column type used for primary keys, foreign keys and other indexed
     * text columns (e.g. {@code TEXT} for SQLite/PostgreSQL, {@code VARCHAR(255)} for MySQL).
     *
     * @return the SQL type name
     */
    public String getTextKeyType() {
        return textKeyType;
    }

    /**
     * Applies vendor-specific session settings to a freshly opened physical connection.
     * The default implementation does nothing.
     *
     * @param connection the newly opened connection
     * @throws SQLException if the settings cannot be applied
     */
    public void configureConnection(Connection connection) throws SQLException {
        // No session configuration required by default.
    }

    /**
     * Builds a parameterized {@code INSERT} statement that silently skips rows whose
     * {@code conflictColumn} value already exists.
     *
     * <p>Table and column names are concatenated into the SQL, so they must only ever be
     * internal constants &mdash; never user input. All values are bound via {@code ?}
     * placeholders, which prevents SQL injection.</p>
     *
     * @param table          the target table
     * @param conflictColumn the unique/primary-key column used for conflict detection
     * @param columns        the columns to insert, in placeholder order
     * @return the SQL statement with one {@code ?} placeholder per column
     */
    public String insertIgnoreSql(String table, String conflictColumn, String... columns) {
        return "INSERT INTO " + table + " (" + String.join(", ", columns) + ") VALUES ("
                + placeholders(columns.length) + ") ON CONFLICT (" + conflictColumn + ") DO NOTHING";
    }

    /**
     * Binds a {@link LocalDate} to a prepared-statement parameter using the representation
     * native to this database. The default uses JDBC 4.2 {@code setObject}.
     *
     * @param statement the prepared statement
     * @param index     the 1-based parameter index
     * @param date      the date to bind, or {@code null} to bind SQL {@code NULL}
     * @throws SQLException if the value cannot be bound
     */
    public void setDate(PreparedStatement statement, int index, LocalDate date) throws SQLException {
        if (date == null) {
            statement.setNull(index, Types.DATE);
        } else {
            statement.setObject(index, date);
        }
    }

    /**
     * Reads a {@link LocalDate} from the given result-set column using the representation
     * native to this database. The default uses JDBC 4.2 {@code getObject}.
     *
     * @param resultSet the result set positioned on a row
     * @param column    the column label
     * @return the date, or {@code null} if the column is SQL {@code NULL}
     * @throws SQLException if the value cannot be read
     */
    public LocalDate getDate(ResultSet resultSet, String column) throws SQLException {
        return resultSet.getObject(column, LocalDate.class);
    }

    /**
     * Indicates whether the URL points to a database that only lives as long as its
     * connection(s), in which case the connection pool keeps a single shared connection.
     * The default implementation returns {@code false}.
     *
     * @param url the JDBC URL
     * @return {@code true} if the URL denotes an in-memory database
     */
    public boolean isInMemory(String url) {
        return false;
    }

    /**
     * Builds a comma-separated list of {@code ?} placeholders.
     *
     * @param count the number of placeholders
     * @return e.g. {@code "?, ?, ?"} for a count of 3
     */
    private static String placeholders(int count) {
        return String.join(", ", java.util.Collections.nCopies(count, "?"));
    }
}
