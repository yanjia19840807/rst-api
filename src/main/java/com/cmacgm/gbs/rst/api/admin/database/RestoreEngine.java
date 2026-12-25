package com.cmacgm.gbs.rst.api.admin.database;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.Configuration;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyIn;

/**
 * Rebuilds a backup in its own schema and then exchanges it with {@code public}
 * in one transaction. Until that exchange commits, the live tables are untouched.
 * The replaced tables stay in {@link #PREVIOUS} so the restore can be undone.
 */
final class RestoreEngine {

    static final String STAGE = "rst_restore";
    static final String PREVIOUS = "rst_previous";

    private static final String FOREIGN_KEYS = """
            SELECT %s
            FROM pg_catalog.pg_constraint x
            JOIN pg_catalog.pg_class c ON c.oid = x.conrelid
            JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = ? AND x.contype = 'f'
            ORDER BY c.relname, x.conname
            """;
    private static final String DROP_FOREIGN_KEYS = FOREIGN_KEYS.formatted(
            "format('ALTER TABLE %I.%I DROP CONSTRAINT %I', n.nspname, c.relname, x.conname)");
    private static final String ADD_FOREIGN_KEYS = FOREIGN_KEYS.formatted(
            "format('ALTER TABLE %I.%I ADD CONSTRAINT %I %s', n.nspname, c.relname, x.conname, "
                    + "pg_get_constraintdef(x.oid))");

    /** Access other database accounts already have on the live tables. */
    private static final String GRANTS = """
            SELECT format('GRANT %s ON %I.%I TO %s', a.privilege_type, ?::text, c.relname,
                          CASE WHEN a.grantee = 0 THEN 'PUBLIC' ELSE quote_ident(pg_get_userbyid(a.grantee)) END)
            FROM pg_catalog.pg_class c
            JOIN pg_catalog.pg_class s ON s.relname = c.relname AND s.relkind = c.relkind
                AND s.relnamespace = (SELECT oid FROM pg_catalog.pg_namespace WHERE nspname = ?)
            CROSS JOIN LATERAL aclexplode(c.relacl) a
            WHERE c.relnamespace = 'public'::regnamespace AND c.relkind IN ('r', 'p') AND a.grantee <> c.relowner
            """;

    private final Connection connection;
    private final Configuration application;
    private final String url;
    private final String user;
    private final String password;

    /**
     * Receives the number of loaded tables.
     */
    interface Progress {

        void loaded(int tables) throws SQLException;
    }

    /**
     * @param connection own connection in auto-commit mode, outside the pool
     * @param application Flyway settings of the application
     * @param url JDBC URL
     * @param user database user
     * @param password database password
     */
    RestoreEngine(Connection connection, Configuration application, String url, String user, String password) {
        this.connection = connection;
        this.application = application;
        this.url = url;
        this.user = user;
        this.password = password;
    }

    /**
     * Builds the tables of the backup's version with the application's own Flyway scripts.
     */
    void prepare(String version) throws SQLException {
        DatabaseSql.execute(connection, "DROP SCHEMA IF EXISTS " + STAGE + " CASCADE");
        DatabaseSql.execute(connection, "CREATE SCHEMA " + STAGE);
        migrate(version);
    }

    /**
     * Loads the rows with foreign keys off, then adds the keys back, which checks every reference.
     */
    void load(Path file, long maxBytes, Progress progress) throws IOException, SQLException {
        List<String> addForeignKeys = DatabaseSql.strings(connection, ADD_FOREIGN_KEYS, STAGE);
        for (String statement : DatabaseSql.strings(connection, DROP_FOREIGN_KEYS, STAGE)) {
            DatabaseSql.execute(connection, statement);
        }
        // Migrations seed some tables. The backup already holds those rows.
        List<String> tables = DatabaseSql.tables(connection, STAGE);
        tables.remove(DatabaseSql.HISTORY);
        DatabaseSql.execute(connection, "TRUNCATE TABLE " + qualified(STAGE, tables));
        try (InputStream raw = Files.newInputStream(file); BackupReader reader = new BackupReader(raw, maxBytes)) {
            if (!new HashSet<>(tables).equals(reader.manifest().tables().keySet())) {
                throw BackupReader.invalid("The tables in the backup do not match its database version.");
            }
            reader.readTables(new CopyHandler(progress));
            for (BackupManifest.SequenceState sequence : reader.manifest().sequences()) {
                DatabaseSql.execute(connection, DatabaseBackupService.setvalStatement(STAGE, sequence));
            }
        }
        for (String statement : addForeignKeys) {
            DatabaseSql.execute(connection, statement);
        }
    }

    /**
     * Upgrades the loaded tables to the application's version.
     */
    void upgrade() throws SQLException {
        migrate("latest");
        for (String table : DatabaseSql.tables(connection, STAGE)) {
            DatabaseSql.execute(connection, "ANALYZE " + DatabaseSql.qualified(STAGE, table));
        }
    }

    /**
     * Exchanges the loaded tables with {@code public} and records the run, all or nothing.
     */
    void replace(UUID run, String actorCcgid, String actorName) throws SQLException {
        transaction(() -> {
            List<String> live = lock(DatabaseSql.PUBLIC);
            for (String grant : DatabaseSql.strings(connection, GRANTS, STAGE, STAGE)) {
                DatabaseSql.execute(connection, grant);
            }
            DatabaseSql.execute(connection, "DROP SCHEMA IF EXISTS " + PREVIOUS + " CASCADE");
            DatabaseSql.execute(connection, "CREATE SCHEMA " + PREVIOUS);
            move(live, DatabaseSql.PUBLIC, PREVIOUS);
            move(DatabaseSql.tables(connection, STAGE), STAGE, DatabaseSql.PUBLIC);
            DatabaseSql.execute(connection, "DROP SCHEMA " + STAGE + " CASCADE");
            audit(run, AuditAction.RESTORE, actorCcgid, actorName);
            RestoreStore.finish(connection, run, RestoreStatus.COMPLETED, null);
        });
    }

    /**
     * Puts the tables from before the last restore back and drops the restored ones.
     */
    void undo(UUID run, String actorCcgid, String actorName) throws SQLException {
        transaction(() -> {
            List<String> live = lock(DatabaseSql.PUBLIC);
            DatabaseSql.execute(connection, "DROP SCHEMA IF EXISTS " + STAGE + " CASCADE");
            DatabaseSql.execute(connection, "CREATE SCHEMA " + STAGE);
            move(live, DatabaseSql.PUBLIC, STAGE);
            move(DatabaseSql.tables(connection, PREVIOUS), PREVIOUS, DatabaseSql.PUBLIC);
            DatabaseSql.execute(connection, "DROP SCHEMA " + STAGE + " CASCADE");
            DatabaseSql.execute(connection, "DROP SCHEMA " + PREVIOUS + " CASCADE");
            audit(run, AuditAction.UNDO, actorCcgid, actorName);
            RestoreStore.finish(connection, run, RestoreStatus.COMPLETED, null);
        });
    }

    void discard() throws SQLException {
        DatabaseSql.execute(connection, "DROP SCHEMA IF EXISTS " + STAGE + " CASCADE");
    }

    /**
     * Some released scripts look up constraints by table name in every schema. The
     * temporary view hides the live tables from them, and {@code currentSchema} keeps
     * {@code public} off the search path.
     */
    private void migrate(String target) {
        String stageUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + STAGE;
        Flyway.configure(application.getClassLoader())
                .dataSource(stageUrl, user, password)
                .locations(application.getLocations())
                .schemas(STAGE)
                .defaultSchema(STAGE)
                .createSchemas(false)
                .initSql("CREATE OR REPLACE TEMP VIEW pg_class AS SELECT * FROM pg_catalog.pg_class "
                        + "WHERE relnamespace = '" + STAGE + "'::regnamespace")
                .target(target)
                .load()
                .migrate();
    }

    private List<String> lock(String schema) throws SQLException {
        DatabaseSql.execute(connection, "SET LOCAL lock_timeout = '60s'");
        List<String> tables = DatabaseSql.tables(connection, schema);
        DatabaseSql.execute(connection, "LOCK TABLE " + qualified(schema, tables) + " IN ACCESS EXCLUSIVE MODE");
        return tables;
    }

    private void move(List<String> tables, String from, String to) throws SQLException {
        for (String table : tables) {
            DatabaseSql.execute(
                    connection, "ALTER TABLE " + DatabaseSql.qualified(from, table) + " SET SCHEMA " + to);
        }
    }

    /** Written after the exchange, because the restore replaces the audit log as well. */
    private void audit(UUID run, AuditAction action, String ccgid, String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO public.audit_event
                    (id, entity_type, entity_id, action, subject_ccgid, subject_name, actor_ccgid, actor_name, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, clock_timestamp())""")) {
            statement.setObject(1, UUID.randomUUID());
            statement.setString(2, AuditEntityType.DATABASE.name());
            statement.setObject(3, run);
            statement.setString(4, action.name());
            statement.setString(5, ccgid);
            statement.setString(6, name);
            statement.setString(7, ccgid);
            statement.setString(8, name);
            statement.executeUpdate();
        }
    }

    private interface Work {

        void run() throws SQLException;
    }

    private void transaction(Work work) throws SQLException {
        connection.setAutoCommit(false);
        try {
            work.run();
            connection.commit();
        } catch (SQLException | RuntimeException exception) {
            connection.rollback();
            throw exception;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private static String qualified(String schema, List<String> tables) {
        return tables.stream().map(table -> DatabaseSql.qualified(schema, table)).collect(Collectors.joining(", "));
    }

    /**
     * Copies rows into the staging tables. Table and column names come from the
     * staging schema; a name the file made up is rejected.
     */
    private final class CopyHandler implements BackupReader.Handler {

        private final Progress progress;
        private CopyIn copy;
        private int loaded;

        private CopyHandler(Progress progress) {
            this.progress = progress;
        }

        @Override
        public void begin(String table, List<String> columns) throws IOException {
            try {
                List<String> known = DatabaseSql.columns(connection, STAGE, table);
                if (known.size() != columns.size() || !new HashSet<>(known).equals(new HashSet<>(columns))) {
                    throw BackupReader.invalid(
                            "The columns of table " + table + " do not match the backup's database version.");
                }
                copy = connection.unwrap(PGConnection.class).getCopyAPI().copyIn(
                        "COPY " + DatabaseSql.qualified(STAGE, table) + " (" + DatabaseSql.columnList(new ArrayList<>(columns))
                                + ") FROM STDIN");
            } catch (SQLException exception) {
                throw new IOException(exception);
            }
        }

        @Override
        public void row(byte[] bytes, int size) throws IOException {
            try {
                copy.writeToCopy(bytes, 0, size);
            } catch (SQLException exception) {
                throw new IOException(exception);
            }
        }

        @Override
        public void end() throws IOException {
            try {
                copy.endCopy();
                loaded++;
                progress.loaded(loaded);
            } catch (SQLException exception) {
                throw new IOException(exception);
            }
        }
    }
}
