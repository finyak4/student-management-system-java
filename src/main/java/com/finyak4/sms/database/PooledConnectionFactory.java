package com.finyak4.sms.database;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Thread-safe {@link ConnectionFactory} that maintains a small, bounded pool of reusable
 * JDBC connections.
 *
 * <p>How it works:</p>
 * <ul>
 *     <li>A fair {@link Semaphore} limits the number of connections in use to
 *         {@link DatabaseConfig#effectivePoolSize()}; callers block for at most
 *         {@link DatabaseConfig#connectionTimeoutMillis()} before an
 *         {@link SQLTimeoutException} is thrown.</li>
 *     <li>Idle physical connections are kept in a {@link BlockingQueue} and validated with
 *         {@link Connection#isValid(int)} before reuse. Broken connections are discarded.</li>
 *     <li>Callers receive a lightweight dynamic proxy. Calling {@code close()} on the proxy
 *         does not close the physical connection; it rolls back any uncommitted work,
 *         restores auto-commit and returns the connection to the pool.</li>
 *     <li>New physical connections are configured through
 *         {@link DatabaseDialect#configureConnection(Connection)} (e.g. SQLite foreign keys).</li>
 * </ul>
 *
 * <p>Note: statements created from a pooled connection report the <em>physical</em>
 * connection from {@code Statement.getConnection()}; callers should always close the
 * connection they obtained from {@link #getConnection()}, not the one returned by a statement.</p>
 */
public final class PooledConnectionFactory implements ConnectionFactory {

    /** Logger for pool lifecycle events and connection problems. */
    private static final Logger LOGGER = Logger.getLogger(PooledConnectionFactory.class.getName());

    /** Seconds allowed for {@link Connection#isValid(int)} when validating idle connections. */
    private static final int VALIDATION_TIMEOUT_SECONDS = 2;

    /** Connection settings (URL, credentials, pool size, timeout). */
    private final DatabaseConfig config;

    /** Dialect derived from the configured URL. */
    private final DatabaseDialect dialect;

    /** Maximum number of connections that may be in use at the same time. */
    private final int maxPoolSize;

    /** Physical connections that are open but currently not borrowed. */
    private final BlockingQueue<Connection> idleConnections;

    /** Permits representing free pool slots; one permit is held per borrowed connection. */
    private final Semaphore permits;

    /** Set once {@link #close()} has been called. */
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /**
     * Creates a pool for the given configuration. Connections are opened lazily on demand.
     *
     * @param config the connection settings
     * @throws NullPointerException if {@code config} is null
     */
    public PooledConnectionFactory(DatabaseConfig config) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.dialect = config.dialect();
        this.maxPoolSize = config.effectivePoolSize();
        this.idleConnections = new LinkedBlockingQueue<>(maxPoolSize);
        this.permits = new Semaphore(maxPoolSize, true);
        LOGGER.info(() -> "Connection pool created: " + config + ", effective pool size " + maxPoolSize);
    }

    /**
     * Borrows a connection from the pool, opening a new physical connection if no valid idle
     * one is available. Blocks while all connections are in use, up to the configured timeout.
     *
     * @return a pooled connection; closing it returns it to the pool
     * @throws SQLTimeoutException if no connection becomes available within the timeout
     * @throws SQLException        if the pool is closed, the thread is interrupted, or the
     *                             database cannot be reached
     */
    @Override
    public Connection getConnection() throws SQLException {
        ensureOpen();
        acquirePermit();
        try {
            Connection physical = pollValidIdleConnection();
            if (physical == null) {
                physical = openPhysicalConnection();
            }
            if (closed.get()) {
                closeQuietly(physical);
                throw new SQLException("Connection pool has been closed.");
            }
            return wrap(physical);
        } catch (SQLException | RuntimeException e) {
            permits.release();
            throw e;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public DatabaseDialect getDialect() {
        return dialect;
    }

    /**
     * Closes the pool: all idle connections are closed immediately, and connections that are
     * currently borrowed are closed as soon as they are returned. Subsequent calls to
     * {@link #getConnection()} fail. Idempotent.
     */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            closeIdleConnections();
            LOGGER.info(() -> "Connection pool closed: " + config.url());
        }
    }

    /**
     * Returns the maximum number of connections this pool hands out simultaneously.
     *
     * @return the effective pool size
     */
    public int getMaxPoolSize() {
        return maxPoolSize;
    }

    /**
     * Returns the number of open physical connections currently waiting in the pool.
     *
     * @return the idle connection count
     */
    public int getIdleConnectionCount() {
        return idleConnections.size();
    }

    /**
     * Indicates whether {@link #close()} has been called.
     *
     * @return {@code true} if the pool is closed
     */
    public boolean isClosed() {
        return closed.get();
    }

    /**
     * Fails fast if the pool has been closed.
     *
     * @throws SQLException if the pool is closed
     */
    private void ensureOpen() throws SQLException {
        if (closed.get()) {
            throw new SQLException("Connection pool has been closed.");
        }
    }

    /**
     * Acquires a pool slot, waiting at most the configured timeout.
     *
     * @throws SQLTimeoutException if the timeout elapses
     * @throws SQLException        if the waiting thread is interrupted
     */
    private void acquirePermit() throws SQLException {
        long timeout = config.connectionTimeoutMillis();
        try {
            if (!permits.tryAcquire(timeout, TimeUnit.MILLISECONDS)) {
                throw new SQLTimeoutException("Timed out after " + timeout
                        + " ms waiting for a database connection (pool size " + maxPoolSize + ").");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLException("Interrupted while waiting for a database connection.", e);
        }
    }

    /**
     * Takes idle connections from the queue until a valid one is found.
     *
     * @return a valid idle connection, or {@code null} if none is available
     */
    private Connection pollValidIdleConnection() {
        Connection candidate;
        while ((candidate = idleConnections.poll()) != null) {
            if (isValid(candidate)) {
                return candidate;
            }
            LOGGER.warning("Discarding invalid pooled connection.");
            closeQuietly(candidate);
        }
        return null;
    }

    /**
     * Opens and configures a new physical connection.
     *
     * @return the new connection
     * @throws SQLException if the connection cannot be opened or configured
     */
    private Connection openPhysicalConnection() throws SQLException {
        Connection connection = (config.username() == null)
                ? DriverManager.getConnection(config.url())
                : DriverManager.getConnection(config.url(), config.username(), config.password());
        try {
            dialect.configureConnection(connection);
        } catch (SQLException | RuntimeException e) {
            closeQuietly(connection);
            throw e;
        }
        LOGGER.fine("Opened new physical database connection.");
        return connection;
    }

    /**
     * Returns a borrowed physical connection to the pool (or closes it if the pool is closed
     * or the connection cannot be reset), then frees its pool slot.
     *
     * @param physical the physical connection being returned
     */
    private void release(Connection physical) {
        try {
            if (closed.get() || physical.isClosed()) {
                closeQuietly(physical);
                return;
            }
            if (!physical.getAutoCommit()) {
                physical.rollback(); // discard any work the borrower forgot to commit
                physical.setAutoCommit(true);
            }
            if (!idleConnections.offer(physical)) {
                closeQuietly(physical);
            }
            if (closed.get()) {
                closeIdleConnections(); // pool was closed concurrently
            }
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Discarding pooled connection that could not be reset.", e);
            closeQuietly(physical);
        } finally {
            permits.release();
        }
    }

    /**
     * Closes every idle connection currently in the queue.
     */
    private void closeIdleConnections() {
        Connection connection;
        while ((connection = idleConnections.poll()) != null) {
            closeQuietly(connection);
        }
    }

    /**
     * Checks whether a physical connection is still usable.
     *
     * @param connection the connection to check
     * @return {@code true} if the connection is open and responsive
     */
    private static boolean isValid(Connection connection) {
        try {
            return !connection.isClosed() && connection.isValid(VALIDATION_TIMEOUT_SECONDS);
        } catch (SQLException e) {
            return false;
        }
    }

    /**
     * Closes a physical connection, logging (but otherwise ignoring) any failure.
     *
     * @param connection the connection to close
     */
    private static void closeQuietly(Connection connection) {
        try {
            connection.close();
        } catch (SQLException e) {
            LOGGER.log(Level.FINE, "Ignoring failure while closing a database connection.", e);
        }
    }

    /**
     * Wraps a physical connection in a proxy whose {@code close()} returns it to the pool.
     *
     * @param physical the physical connection
     * @return the proxy handed to callers
     */
    private Connection wrap(Connection physical) {
        return (Connection) Proxy.newProxyInstance(
                PooledConnectionFactory.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                new PooledConnectionHandler(physical));
    }

    /**
     * Invocation handler backing the pooled-connection proxy. Delegates every call to the
     * physical connection except {@code close()} / {@code isClosed()}, and rejects use of the
     * proxy after it has been returned to the pool.
     */
    private final class PooledConnectionHandler implements InvocationHandler {

        /** The underlying physical connection. */
        private final Connection physical;

        /** Set once the proxy has been closed (i.e. returned to the pool). */
        private final AtomicBoolean returned = new AtomicBoolean(false);

        /**
         * Creates a handler for the given physical connection.
         *
         * @param physical the physical connection to delegate to
         */
        private PooledConnectionHandler(Connection physical) {
            this.physical = physical;
        }

        /**
         * Dispatches a method call made on the proxy.
         *
         * @param proxy  the proxy instance
         * @param method the invoked method
         * @param args   the call arguments
         * @return the result of the call
         * @throws Throwable whatever the physical connection throws, or an {@link SQLException}
         *                   if the proxy has already been returned to the pool
         */
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            switch (method.getName()) {
                case "close" -> {
                    if (returned.compareAndSet(false, true)) {
                        release(physical);
                    }
                    return null;
                }
                case "isClosed" -> {
                    if (returned.get()) {
                        return true;
                    }
                }
                case "equals" -> {
                    return proxy == args[0];
                }
                case "hashCode" -> {
                    return System.identityHashCode(proxy);
                }
                case "toString" -> {
                    return "PooledConnection[" + physical + (returned.get() ? ", returned" : "") + "]";
                }
                default -> {
                    // fall through to delegation below
                }
            }
            if (returned.get()) {
                throw new SQLException("This connection has already been returned to the pool.");
            }
            try {
                return method.invoke(physical, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
    }
}
