package com.finyak4.sms.database;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * A single, versioned, forward-only schema change.
 *
 * <p>Migrations are applied in ascending {@code version} order by {@link SchemaMigrator},
 * each inside its own transaction, and are recorded in the {@code schema_version} table so
 * that every migration runs exactly once per database. Once a migration has been released
 * it must never be edited; schema changes are made by adding a new migration with a higher
 * version, which lets existing databases be upgraded without data loss.</p>
 *
 * <p>The statements are produced by a function of the {@link DatabaseDialect} so that a
 * migration can adapt column types or syntax to the target database.</p>
 *
 * @param version           the unique, positive schema version this migration upgrades to
 * @param description       a short human-readable description, stored in {@code schema_version}
 * @param statementProvider produces the DDL/DML statements for a given dialect
 */
public record Migration(int version, String description,
                        Function<DatabaseDialect, List<String>> statementProvider) {

    /**
     * Validates the migration definition.
     *
     * @throws IllegalArgumentException if the version is not positive or the description is blank
     * @throws NullPointerException     if the statement provider is null
     */
    public Migration {
        if (version < 1) {
            throw new IllegalArgumentException("Migration version must be positive, was " + version);
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Migration description must not be blank.");
        }
        Objects.requireNonNull(statementProvider, "statementProvider must not be null");
    }

    /**
     * Returns the SQL statements of this migration for the given dialect.
     *
     * @param dialect the target database dialect
     * @return an immutable list of SQL statements, executed in order
     */
    public List<String> statements(DatabaseDialect dialect) {
        return List.copyOf(statementProvider.apply(dialect));
    }
}
