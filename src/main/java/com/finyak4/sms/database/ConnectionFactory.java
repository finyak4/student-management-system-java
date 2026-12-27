package com.finyak4.sms.database;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Abstraction for obtaining JDBC {@link Connection}s.
 *
 * <p>The repository layer depends only on this interface, never on
 * {@link java.sql.DriverManager} directly. This decouples data-access code from the way
 * connections are created (plain driver, pooled, container-managed {@code DataSource},
 * in-memory test database, ...) and from the concrete database vendor.</p>
 *
 * <p>Implementations <strong>must be thread-safe</strong>: {@link #getConnection()} may be
 * called concurrently from the GUI thread, background workers and shutdown hooks. Each
 * returned connection, however, is meant to be used by a single thread and must be
 * closed by the caller, ideally with try-with-resources:</p>
 *
 * <pre>{@code
 * try (Connection connection = factory.getConnection();
 *      PreparedStatement statement = connection.prepareStatement(sql)) {
 *     ...
 * }
 * }</pre>
 */
public interface ConnectionFactory extends AutoCloseable {

    /**
     * Obtains a ready-to-use connection. The caller owns the connection and must close it.
     *
     * @return an open JDBC connection
     * @throws SQLException if no connection can be obtained (e.g. the database is unreachable,
     *                      the factory has been closed, or a timeout elapsed)
     */
    Connection getConnection() throws SQLException;

    /**
     * Returns the SQL dialect of the database this factory connects to.
     *
     * @return the database dialect
     */
    DatabaseDialect getDialect();

    /**
     * Releases all resources held by the factory (e.g. pooled connections). After this call
     * {@link #getConnection()} fails. Calling {@code close()} more than once has no effect.
     */
    @Override
    void close();
}
