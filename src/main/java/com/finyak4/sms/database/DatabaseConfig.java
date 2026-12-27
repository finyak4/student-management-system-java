package com.finyak4.sms.database;

/**
 * Immutable database connection settings.
 *
 * <p>Settings can be created programmatically or read from JVM system properties, which
 * makes it possible to switch databases (e.g. from SQLite to PostgreSQL) without
 * recompiling:</p>
 *
 * <pre>
 * java -Dsms.db.url=jdbc:postgresql://localhost:5432/sms \
 *      -Dsms.db.user=sms -Dsms.db.password=secret -Dsms.db.poolSize=8 ...
 * </pre>
 *
 * @param url                     the JDBC URL; its prefix determines the {@link DatabaseDialect}
 * @param username                the database user, or {@code null} if not required (SQLite)
 * @param password                the database password, or {@code null} if not required
 * @param maxPoolSize             the maximum number of simultaneously open connections (&ge; 1)
 * @param connectionTimeoutMillis how long a caller waits for a free pooled connection (&gt; 0)
 */
public record DatabaseConfig(String url, String username, String password,
                             int maxPoolSize, long connectionTimeoutMillis) {

    /** Default JDBC URL: an SQLite file named {@code students.db} in the working directory. */
    public static final String DEFAULT_URL = "jdbc:sqlite:students.db";

    /** Default maximum number of pooled connections. */
    public static final int DEFAULT_POOL_SIZE = 4;

    /** Default time (ms) to wait for a free pooled connection. */
    public static final long DEFAULT_CONNECTION_TIMEOUT_MILLIS = 10_000L;

    /** System property holding the JDBC URL. */
    public static final String PROPERTY_URL = "sms.db.url";

    /** System property holding the database user name. */
    public static final String PROPERTY_USER = "sms.db.user";

    /** System property holding the database password. */
    public static final String PROPERTY_PASSWORD = "sms.db.password";

    /** System property holding the maximum pool size. */
    public static final String PROPERTY_POOL_SIZE = "sms.db.poolSize";

    /**
     * Validates and normalises the configuration.
     *
     * @throws IllegalArgumentException if the URL is blank or unsupported, the pool size is
     *                                  less than 1, or the timeout is not positive
     */
    public DatabaseConfig {
        DatabaseDialect.fromUrl(url); // validates null/blank/unsupported URLs
        url = url.trim();
        if (maxPoolSize < 1) {
            throw new IllegalArgumentException("maxPoolSize must be at least 1, was " + maxPoolSize);
        }
        if (connectionTimeoutMillis <= 0) {
            throw new IllegalArgumentException("connectionTimeoutMillis must be positive, was "
                    + connectionTimeoutMillis);
        }
    }

    /**
     * Creates a configuration for the given URL with no credentials and default pool settings.
     *
     * @param url the JDBC URL
     * @return the configuration
     * @throws IllegalArgumentException if the URL is blank or unsupported
     */
    public static DatabaseConfig of(String url) {
        return new DatabaseConfig(url, null, null, DEFAULT_POOL_SIZE, DEFAULT_CONNECTION_TIMEOUT_MILLIS);
    }

    /**
     * Creates a configuration from the {@code sms.db.*} system properties, falling back to
     * {@link #DEFAULT_URL} and {@link #DEFAULT_POOL_SIZE} when a property is absent.
     *
     * @return the configuration
     * @throws IllegalArgumentException if a property holds an invalid value
     */
    public static DatabaseConfig fromSystemProperties() {
        String url = System.getProperty(PROPERTY_URL, DEFAULT_URL);
        String user = System.getProperty(PROPERTY_USER);
        String password = System.getProperty(PROPERTY_PASSWORD);
        String poolSizeValue = System.getProperty(PROPERTY_POOL_SIZE);
        int poolSize = DEFAULT_POOL_SIZE;
        if (poolSizeValue != null && !poolSizeValue.isBlank()) {
            try {
                poolSize = Integer.parseInt(poolSizeValue.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("System property " + PROPERTY_POOL_SIZE
                        + " must be an integer, was '" + poolSizeValue + "'", e);
            }
        }
        return new DatabaseConfig(url, user, password, poolSize, DEFAULT_CONNECTION_TIMEOUT_MILLIS);
    }

    /**
     * Returns the SQL dialect derived from the JDBC URL.
     *
     * @return the database dialect
     */
    public DatabaseDialect dialect() {
        return DatabaseDialect.fromUrl(url);
    }

    /**
     * Returns the pool size actually used. In-memory databases exist only as long as a
     * connection to them is open and are private to that connection, so they are always
     * served by exactly one shared connection.
     *
     * @return the effective maximum pool size
     */
    public int effectivePoolSize() {
        return dialect().isInMemory(url) ? 1 : maxPoolSize;
    }

    /**
     * Returns a string representation with the password masked, so that configurations can
     * be logged safely.
     *
     * @return a log-safe description of this configuration
     */
    @Override
    public String toString() {
        return "DatabaseConfig[url=" + url
                + ", username=" + username
                + ", password=" + (password == null ? "null" : "******")
                + ", maxPoolSize=" + maxPoolSize
                + ", connectionTimeoutMillis=" + connectionTimeoutMillis + "]";
    }
}
