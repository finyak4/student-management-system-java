package com.finyak4.sms.database;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link DatabaseDialect}, {@link DatabaseConfig},
 * {@link PooledConnectionFactory}, {@link Migration}, and {@link SchemaMigrator}.
 */
class DatabaseInfrastructureTest {

    @Test
    void dialectDetectionAndSqlGeneration() {
        assertEquals(DatabaseDialect.SQLITE, DatabaseDialect.fromUrl("jdbc:sqlite:students.db"));
        assertEquals(DatabaseDialect.MYSQL, DatabaseDialect.fromUrl("jdbc:mysql://localhost:3306/sms"));
        assertEquals(DatabaseDialect.POSTGRESQL, DatabaseDialect.fromUrl("jdbc:postgresql://localhost:5432/sms"));

        assertEquals("TEXT", DatabaseDialect.SQLITE.getTextKeyType());
        assertEquals("VARCHAR(255)", DatabaseDialect.MYSQL.getTextKeyType());
        assertEquals("TEXT", DatabaseDialect.POSTGRESQL.getTextKeyType());

        assertTrue(DatabaseDialect.SQLITE.isInMemory("jdbc:sqlite::memory:"));
        assertTrue(DatabaseDialect.SQLITE.isInMemory("jdbc:sqlite:file:test?mode=memory"));
        assertFalse(DatabaseDialect.SQLITE.isInMemory("jdbc:sqlite:students.db"));
        assertFalse(DatabaseDialect.POSTGRESQL.isInMemory("jdbc:postgresql://localhost/sms"));

        assertEquals("INSERT IGNORE INTO courses (courseCode) VALUES (?)",
                DatabaseDialect.MYSQL.insertIgnoreSql("courses", "courseCode", "courseCode"));
        assertEquals("INSERT INTO courses (courseCode) VALUES (?) ON CONFLICT (courseCode) DO NOTHING",
                DatabaseDialect.SQLITE.insertIgnoreSql("courses", "courseCode", "courseCode"));

        assertThrows(IllegalArgumentException.class, () -> DatabaseDialect.fromUrl(null));
        assertThrows(IllegalArgumentException.class, () -> DatabaseDialect.fromUrl("jdbc:oracle:thin:@host"));
    }

    @Test
    void databaseConfigValidationAndPasswordMasking() {
        DatabaseConfig inMem = DatabaseConfig.of("jdbc:sqlite::memory:");
        assertEquals(1, inMem.effectivePoolSize());
        assertTrue(inMem.toString().contains("password=null"));

        DatabaseConfig secret = new DatabaseConfig("jdbc:postgresql://localhost/sms", "admin", "s3cr3t", 8, 5000);
        assertEquals(8, secret.effectivePoolSize());
        assertFalse(secret.toString().contains("s3cr3t"));
        assertTrue(secret.toString().contains("password=******"));

        assertThrows(IllegalArgumentException.class,
                () -> new DatabaseConfig("jdbc:sqlite:a.db", null, null, 0, 1000));
        assertThrows(IllegalArgumentException.class,
                () -> new DatabaseConfig("jdbc:sqlite:a.db", null, null, 2, 0));
    }

    @Test
    void pooledConnectionFactoryReusesConnectionsAndEnforcesTimeout() throws Exception {
        DatabaseConfig config = new DatabaseConfig("jdbc:sqlite::memory:", null, null, 4, 150);
        try (PooledConnectionFactory pool = new PooledConnectionFactory(config)) {
            assertEquals(1, pool.getMaxPoolSize());
            assertFalse(pool.isClosed());

            Connection first = pool.getConnection();
            assertFalse(first.isClosed());

            // Pool size is 1 for in-memory SQLite, so borrowing a second connection must time out
            assertThrows(SQLTimeoutException.class, pool::getConnection);

            // Closing the proxy returns the physical connection to the idle queue
            first.close();
            assertTrue(first.isClosed());
            assertEquals(1, pool.getIdleConnectionCount());

            // Using a returned proxy must fail
            assertThrows(SQLException.class, first::createStatement);

            // Re-borrowing reuses the idle connection
            try (Connection second = pool.getConnection()) {
                assertFalse(second.isClosed());
                assertEquals(0, pool.getIdleConnectionCount());
            }
            assertEquals(1, pool.getIdleConnectionCount());
        }
    }

    @Test
    void pooledConnectionFactoryRejectsBorrowAfterClose() {
        PooledConnectionFactory pool = new PooledConnectionFactory(DatabaseConfig.of("jdbc:sqlite::memory:"));
        pool.close();
        assertTrue(pool.isClosed());
        assertThrows(SQLException.class, pool::getConnection);
    }

    @Test
    void schemaMigratorAppliesIdempotentlyAndRollsBackFailingMigration() throws Exception {
        try (PooledConnectionFactory pool = new PooledConnectionFactory(DatabaseConfig.of("jdbc:sqlite::memory:"))) {
            SchemaMigrator migrator = new SchemaMigrator(pool);
            assertEquals(0, migrator.getCurrentVersion());
            int latest = migrator.getLatestVersion();
            assertEquals(4, latest);

            assertEquals(latest, migrator.migrate());
            assertEquals(latest, migrator.migrate()); // idempotent
            assertEquals(latest, migrator.getCurrentVersion());

            // A failing V5 migration must roll back and leave the DB at V4
            Migration brokenV5 = new Migration(5, "Broken migration", d -> List.of("THIS IS NOT VALID SQL"));
            List<Migration> withBroken = new java.util.ArrayList<>(SchemaMigrations.all());
            withBroken.add(brokenV5);
            SchemaMigrator failingMigrator = new SchemaMigrator(pool, withBroken);
            assertThrows(SQLException.class, failingMigrator::migrate);
            assertEquals(latest, migrator.getCurrentVersion());
        }
    }

    @Test
    void migrationValidationRejectsInvalidVersionsAndDuplicates() {
        assertThrows(IllegalArgumentException.class, () -> new Migration(0, "bad", d -> List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Migration(1, "  ", d -> List.of()));

        try (PooledConnectionFactory pool = new PooledConnectionFactory(DatabaseConfig.of("jdbc:sqlite::memory:"))) {
            Migration m1 = new Migration(1, "first", d -> List.of());
            Migration dup = new Migration(1, "duplicate", d -> List.of());
            assertThrows(IllegalArgumentException.class, () -> new SchemaMigrator(pool, List.of(m1, dup)));
        }
    }
}
