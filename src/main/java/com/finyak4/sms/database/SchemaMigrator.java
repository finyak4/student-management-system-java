package com.finyak4.sms.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Applies pending {@link Migration}s to a database and tracks the current schema version.
 *
 * <p>The applied versions are stored in a {@code schema_version} table:</p>
 * <pre>
 * schema_version (version INTEGER PRIMARY KEY, description TEXT NOT NULL, appliedOn TEXT NOT NULL)
 * </pre>
 *
 * <p>On {@link #migrate()} every migration whose version is greater than the highest
 * recorded version is executed in ascending order. Each migration runs in its own
 * transaction together with the insertion of its {@code schema_version} row, so a failing
 * migration is rolled back completely and leaves the database at the previous version
 * (on databases with transactional DDL such as SQLite and PostgreSQL).</p>
 */
public final class SchemaMigrator {

    /** Logger for applied migrations and version mismatches. */
    private static final Logger LOGGER = Logger.getLogger(SchemaMigrator.class.getName());

    /** Name of the table recording applied migrations. */
    public static final String VERSION_TABLE = "schema_version";

    /** Source of connections to the database being migrated. */
    private final ConnectionFactory connectionFactory;

    /** Known migrations, sorted by ascending version. */
    private final List<Migration> migrations;

    /**
     * Creates a migrator using the application's schema history ({@link SchemaMigrations#all()}).
     *
     * @param connectionFactory the source of database connections
     * @throws NullPointerException if {@code connectionFactory} is null
     */
    public SchemaMigrator(ConnectionFactory connectionFactory) {
        this(connectionFactory, SchemaMigrations.all());
    }

    /**
     * Creates a migrator for an explicit list of migrations.
     *
     * @param connectionFactory the source of database connections
     * @param migrations        the migrations to manage (any order; versions must be unique)
     * @throws NullPointerException     if an argument or migration is null
     * @throws IllegalArgumentException if two migrations share the same version
     */
    public SchemaMigrator(ConnectionFactory connectionFactory, List<Migration> migrations) {
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory must not be null");
        List<Migration> sorted = new ArrayList<>(Objects.requireNonNull(migrations, "migrations must not be null"));
        sorted.sort(Comparator.comparingInt(Migration::version));
        for (int i = 1; i < sorted.size(); i++) {
            if (sorted.get(i).version() == sorted.get(i - 1).version()) {
                throw new IllegalArgumentException("Duplicate migration version " + sorted.get(i).version());
            }
        }
        this.migrations = List.copyOf(sorted);
    }

    /**
     * Brings the database schema up to date by applying all pending migrations.
     *
     * @return the schema version after migration
     * @throws SQLException if the version table cannot be accessed or a migration fails
     *                      (the failing migration is rolled back)
     */
    public synchronized int migrate() throws SQLException {
        DatabaseDialect dialect = connectionFactory.getDialect();
        try (Connection connection = connectionFactory.getConnection()) {
            createVersionTable(connection, dialect);
            int currentVersion = readCurrentVersion(connection);
            int latestVersion = getLatestVersion();
            if (currentVersion > latestVersion) {
                LOGGER.warning("Database schema version " + currentVersion
                        + " is newer than the latest version known to this application (" + latestVersion + ").");
                return currentVersion;
            }
            for (Migration migration : migrations) {
                if (migration.version() > currentVersion) {
                    apply(connection, dialect, migration);
                    currentVersion = migration.version();
                }
            }
            final int finalVersion = currentVersion;
            LOGGER.info(() -> "Database schema is at version " + finalVersion);
            return currentVersion;
        }
    }

    /**
     * Returns the schema version currently recorded in the database ({@code 0} if no
     * migration has been applied yet).
     *
     * @return the current schema version
     * @throws SQLException if the version table cannot be accessed
     */
    public int getCurrentVersion() throws SQLException {
        try (Connection connection = connectionFactory.getConnection()) {
            createVersionTable(connection, connectionFactory.getDialect());
            return readCurrentVersion(connection);
        }
    }

    /**
     * Returns the highest version among the known migrations ({@code 0} if there are none).
     *
     * @return the latest known schema version
     */
    public int getLatestVersion() {
        return migrations.isEmpty() ? 0 : migrations.get(migrations.size() - 1).version();
    }

    /**
     * Creates the {@code schema_version} table if it does not exist yet.
     *
     * @param connection the connection to use
     * @param dialect    the database dialect
     * @throws SQLException if the table cannot be created
     */
    private static void createVersionTable(Connection connection, DatabaseDialect dialect) throws SQLException {
        String text = dialect.getTextKeyType();
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS " + VERSION_TABLE + " ("
                    + "version INTEGER PRIMARY KEY, "
                    + "description " + text + " NOT NULL, "
                    + "appliedOn " + text + " NOT NULL)");
        }
    }

    /**
     * Reads the highest applied migration version.
     *
     * @param connection the connection to use
     * @return the highest version, or {@code 0} if the table is empty
     * @throws SQLException if the query fails
     */
    private static int readCurrentVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT MAX(version) FROM " + VERSION_TABLE)) {
            return resultSet.next() ? resultSet.getInt(1) : 0; // MAX of no rows is NULL -> 0
        }
    }

    /**
     * Executes one migration and records it, atomically.
     *
     * @param connection the connection to use
     * @param dialect    the database dialect
     * @param migration  the migration to apply
     * @throws SQLException if any statement fails; the transaction is rolled back
     */
    private static void apply(Connection connection, DatabaseDialect dialect, Migration migration) throws SQLException {
        LOGGER.info(() -> "Applying migration V" + migration.version() + ": " + migration.description());
        connection.setAutoCommit(false);
        try {
            try (Statement statement = connection.createStatement()) {
                for (String sql : migration.statements(dialect)) {
                    statement.execute(sql);
                }
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO " + VERSION_TABLE + " (version, description, appliedOn) VALUES (?, ?, ?)")) {
                insert.setInt(1, migration.version());
                insert.setString(2, migration.description());
                insert.setString(3, Instant.now().toString());
                insert.executeUpdate();
            }
            connection.commit();
        } catch (SQLException | RuntimeException e) {
            LOGGER.log(Level.SEVERE, "Migration V" + migration.version() + " failed; rolling back.", e);
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        } finally {
            connection.setAutoCommit(true);
        }
    }
}
