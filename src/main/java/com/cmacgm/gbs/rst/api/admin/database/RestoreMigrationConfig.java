package com.cmacgm.gbs.rst.api.admin.database;

import java.sql.Connection;
import java.sql.SQLException;

import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Drops the tables kept for Undo restore before a new database version is applied.
 * They have the old structure, and migrations that look up constraints by table name
 * would find them.
 */
@Configuration
public class RestoreMigrationConfig {

    private static final Logger log = LoggerFactory.getLogger(RestoreMigrationConfig.class);

    @Bean
    FlywayMigrationStrategy restoreAwareMigration() {
        return flyway -> {
            if (flyway.info().pending().length > 0) {
                dropKeptTables(flyway);
            }
            flyway.migrate();
        };
    }

    private static void dropKeptTables(Flyway flyway) {
        try (Connection connection = flyway.getConfiguration().getDataSource().getConnection()) {
            if (!DatabaseSql.isPostgreSQL(connection.getMetaData().getDatabaseProductName())) {
                return;
            }
            if (RestoreStore.running(connection)) {
                throw new IllegalStateException("A database restore is running. Start this version after it finishes.");
            }
            for (String schema : new String[] {RestoreEngine.STAGE, RestoreEngine.PREVIOUS}) {
                if (DatabaseSql.schemaExists(connection, schema)) {
                    log.warn("Dropping schema {} before the database upgrade", schema);
                    DatabaseSql.execute(connection, "DROP SCHEMA " + schema + " CASCADE");
                }
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Tables kept by a restore could not be dropped", exception);
        }
    }
}
