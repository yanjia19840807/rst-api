package com.cmacgm.gbs.rst.api.admin.database;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import javax.sql.DataSource;

import com.cmacgm.gbs.rst.api.admin.database.BackupManifest.Migration;
import com.cmacgm.gbs.rst.api.admin.database.BackupManifest.SequenceState;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Streams schema {@code public} as a compressed {@code psql} script. The Database
 * page restores the same file, and reads only its manifest and rows.
 */
@Service
public class DatabaseBackupService {

    private static final Logger log = LoggerFactory.getLogger(DatabaseBackupService.class);

    private static final String SEQUENCES = """
            SELECT sequencename, start_value, last_value
            FROM pg_catalog.pg_sequences
            WHERE schemaname = 'public'
            ORDER BY sequencename
            """;

    private static final String MIGRATIONS = """
            SELECT version, checksum
            FROM public.flyway_schema_history
            WHERE success AND version IS NOT NULL
            ORDER BY installed_rank
            """;

    /** Objects the script cannot create. The schema has none today. */
    private static final String UNSUPPORTED = """
            SELECT kind || ' ' || name FROM (
                SELECT 'relation' AS kind, c.relname::text AS name
                FROM pg_catalog.pg_class c
                WHERE c.relnamespace = 'public'::regnamespace
                  AND (c.relkind IN ('v', 'm', 'S', 'p', 'f') OR c.relispartition)
                UNION ALL
                SELECT 'type', t.typname::text
                FROM pg_catalog.pg_type t
                WHERE t.typnamespace = 'public'::regnamespace AND t.typtype IN ('e', 'd')
                UNION ALL
                SELECT 'function', p.proname::text
                FROM pg_catalog.pg_proc p
                WHERE p.pronamespace = 'public'::regnamespace
                  AND NOT EXISTS (SELECT 1 FROM pg_catalog.pg_depend d
                                  WHERE d.classid = 'pg_proc'::regclass AND d.objid = p.oid AND d.deptype = 'e')
                UNION ALL
                SELECT 'trigger', g.tgname::text
                FROM pg_catalog.pg_trigger g
                JOIN pg_catalog.pg_class c ON c.oid = g.tgrelid
                WHERE c.relnamespace = 'public'::regnamespace AND NOT g.tgisinternal
            ) found
            ORDER BY 1
            """;

    private static final String COLUMN_DEFINITIONS = """
            SELECT quote_ident(a.attname) || ' ' || format_type(a.atttypid, a.atttypmod)
                || CASE WHEN a.attgenerated = 's'
                        THEN ' GENERATED ALWAYS AS (' || pg_get_expr(d.adbin, d.adrelid) || ') STORED'
                        WHEN d.adbin IS NOT NULL THEN ' DEFAULT ' || pg_get_expr(d.adbin, d.adrelid)
                        ELSE '' END
                || CASE WHEN a.attnotnull THEN ' NOT NULL' ELSE '' END
            FROM pg_catalog.pg_attribute a
            JOIN pg_catalog.pg_class c ON c.oid = a.attrelid
            LEFT JOIN pg_catalog.pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
            WHERE c.relnamespace = 'public'::regnamespace AND c.relname = ? AND c.relkind = 'r'
              AND a.attnum > 0 AND NOT a.attisdropped
            ORDER BY a.attnum
            """;

    private static final String CONSTRAINTS = """
            SELECT format('ALTER TABLE public.%I ADD CONSTRAINT %I %s;',
                          c.relname, x.conname, pg_get_constraintdef(x.oid))
            FROM pg_catalog.pg_constraint x
            JOIN pg_catalog.pg_class c ON c.oid = x.conrelid
            WHERE c.relnamespace = 'public'::regnamespace AND x.contype IN ('p', 'u', 'c', 'x', 'f')
            ORDER BY CASE x.contype WHEN 'p' THEN 0 WHEN 'u' THEN 1 WHEN 'f' THEN 3 ELSE 2 END,
                     c.relname, x.conname
            """;

    private static final String INDEXES = """
            SELECT pg_get_indexdef(i.indexrelid) || ';'
            FROM pg_catalog.pg_index i
            JOIN pg_catalog.pg_class c ON c.oid = i.indrelid
            WHERE c.relnamespace = 'public'::regnamespace
              AND NOT EXISTS (SELECT 1 FROM pg_catalog.pg_constraint x
                              WHERE x.conindid = i.indexrelid AND x.contype IN ('p', 'u', 'x'))
            ORDER BY 1
            """;

    private final DataSource dataSource;
    private final DatabaseEnvironment environment;
    private final Clock clock;

    /**
     * @param dataSource application database
     * @param environment name written into the file
     * @param clock backup time
     */
    public DatabaseBackupService(DataSource dataSource, DatabaseEnvironment environment, Clock clock) {
        this.dataSource = dataSource;
        this.environment = environment;
        this.clock = clock;
    }

    /**
     * Rejects a backup that cannot be written, before the download starts.
     *
     * @param kind requested content
     */
    public void requireAvailable(BackupKind kind) {
        try (Connection connection = dataSource.getConnection()) {
            if (!DatabaseSql.isPostgreSQL(connection.getMetaData().getDatabaseProductName())) {
                throw new ApiException(
                        HttpStatus.NOT_IMPLEMENTED,
                        "backup-requires-postgresql",
                        "Database backup is available only for PostgreSQL.");
            }
            if (kind == BackupKind.SCHEMA_DATA) {
                List<String> unsupported = DatabaseSql.strings(connection, UNSUPPORTED);
                if (!unsupported.isEmpty()) {
                    throw new ApiException(
                            HttpStatus.CONFLICT,
                            "backup-schema-unsupported",
                            "Schema + data cannot include " + String.join(", ", unsupported)
                                    + ". Download Data instead.");
                }
            }
        } catch (SQLException exception) {
            log.error("Database backup could not be started", exception);
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "backup-failed",
                    "Database backup could not be started.");
        }
    }

    /**
     * Writes a gzip file. The caller keeps {@code output} open. A failed backup
     * leaves the gzip stream unfinished, so it cannot pass for a complete file.
     *
     * @param output download stream
     * @param kind content
     * @param actor signed-in CCGID
     * @throws IOException when the snapshot cannot be read or written
     */
    public void write(OutputStream output, BackupKind kind, String actor) throws IOException {
        long started = System.nanoTime();
        String who = actor == null || actor.isBlank() ? "unknown" : actor;
        GZIPOutputStream gzip = new GZIPOutputStream(output, 64 * 1024);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            try {
                log.info("Database backup {} started by {}", kind, who);
                writeScript(connection, gzip, kind, who);
            } finally {
                connection.rollback();
            }
        } catch (SQLException exception) {
            throw new IOException("Database backup failed", exception);
        }
        gzip.finish();
        gzip.flush();
        log.info("Database backup {} finished by {} in {} ms", kind, who, (System.nanoTime() - started) / 1_000_000L);
    }

    private void writeScript(Connection connection, OutputStream output, BackupKind kind, String actor)
            throws IOException, SQLException {
        List<String> tables = DatabaseSql.tables(connection, DatabaseSql.PUBLIC);
        tables.remove(DatabaseSql.HISTORY);
        BackupManifest manifest = manifest(connection, kind, actor, tables);
        line(output, BackupReader.TITLE);
        line(output, BackupReader.MANIFEST_PREFIX + BackupReader.json(manifest));
        line(output, "-- Restore this file on the Database page, or with psql as the owner of the tables:");
        line(output, "--   gunzip -c <file> | psql -v ON_ERROR_STOP=1 -d rst");
        line(output, kind == BackupKind.DATA
                ? "-- The database must already have the tables of version " + manifest.version() + ". All rows are replaced."
                : "-- The database must be empty.");
        line(output, "SET client_encoding = 'UTF8';");
        line(output, "BEGIN;");
        if (kind == BackupKind.DATA) {
            dataPreamble(output, manifest, tables);
        } else {
            createTables(connection, output, tables);
        }
        CopyManager copy = connection.unwrap(PGConnection.class).getCopyAPI();
        for (String table : tables) {
            copyTable(connection, copy, output, table);
        }
        if (kind == BackupKind.DATA) {
            for (SequenceState sequence : manifest.sequences()) {
                line(output, setvalStatement(DatabaseSql.PUBLIC, sequence));
            }
            line(output, ADD_FOREIGN_KEYS);
        } else {
            copyTable(connection, copy, output, DatabaseSql.HISTORY);
            List<String> constraints = DatabaseSql.strings(connection, CONSTRAINTS);
            for (String statement : constraints) {
                if (!statement.contains(" FOREIGN KEY ")) {
                    line(output, statement);
                }
            }
            for (String statement : DatabaseSql.strings(connection, INDEXES)) {
                line(output, statement);
            }
            for (String statement : constraints) {
                if (statement.contains(" FOREIGN KEY ")) {
                    line(output, statement);
                }
            }
        }
        line(output, "COMMIT;");
        line(output, BackupReader.COMPLETE);
    }

    private BackupManifest manifest(Connection connection, BackupKind kind, String actor, List<String> tables)
            throws SQLException {
        Map<String, Long> rows = new LinkedHashMap<>();
        for (String table : tables) {
            rows.put(table, DatabaseSql.number(
                    connection, "SELECT count(*) FROM " + DatabaseSql.qualified(DatabaseSql.PUBLIC, table)));
        }
        List<Migration> migrations = migrations(connection, MIGRATIONS);
        if (migrations.isEmpty()) {
            throw new SQLException("Flyway history is empty");
        }
        return new BackupManifest(
                BackupManifest.FORMAT,
                kind,
                environment.name(),
                clock.instant(),
                actor,
                migrations.getLast().version(),
                migrations,
                rows,
                sequences(connection));
    }

    static List<Migration> migrations(Connection connection, String sql) throws SQLException {
        List<Migration> migrations = new ArrayList<>();
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                int checksum = rows.getInt(2);
                migrations.add(new Migration(rows.getString(1), rows.wasNull() ? null : checksum));
            }
        }
        return migrations;
    }

    private static List<SequenceState> sequences(Connection connection) throws SQLException {
        List<SequenceState> sequences = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(SEQUENCES)) {
            while (rows.next()) {
                String name = rows.getString(1);
                long start = rows.getLong(2);
                long last = rows.getLong(3);
                sequences.add(rows.wasNull()
                        ? new SequenceState(name, start, false)
                        : new SequenceState(name, last, true));
            }
        }
        return sequences;
    }

    private static final String DROP_FOREIGN_KEYS = """
            CREATE TEMP TABLE rst_backup_fk ON COMMIT DROP AS
                SELECT format('%I.%I', n.nspname, c.relname) AS tab, x.conname, pg_get_constraintdef(x.oid) AS def
                FROM pg_constraint x
                JOIN pg_class c ON c.oid = x.conrelid
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public' AND x.contype = 'f';
            DO $rst$
            DECLARE fk record;
            BEGIN
                FOR fk IN SELECT * FROM rst_backup_fk LOOP
                    EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.tab, fk.conname);
                END LOOP;
            END $rst$;""";

    private static final String ADD_FOREIGN_KEYS = """
            DO $rst$
            DECLARE fk record;
            BEGIN
                FOR fk IN SELECT * FROM rst_backup_fk LOOP
                    EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I %s', fk.tab, fk.conname, fk.def);
                END LOOP;
            END $rst$;""";

    private static void dataPreamble(OutputStream output, BackupManifest manifest, List<String> tables)
            throws IOException {
        line(output, """
                DO $rst$
                DECLARE current_version text;
                BEGIN
                    SELECT version INTO current_version FROM public.flyway_schema_history
                    WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1;
                    IF current_version IS DISTINCT FROM %s THEN
                        RAISE EXCEPTION 'This Data backup needs database version %%, found %%', %s, current_version;
                    END IF;
                END $rst$;""".formatted(
                DatabaseSql.quoteLiteral(manifest.version()), DatabaseSql.quoteLiteral(manifest.version())));
        line(output, DROP_FOREIGN_KEYS);
        line(output, "TRUNCATE TABLE");
        for (int i = 0; i < tables.size(); i++) {
            line(output, "    " + DatabaseSql.qualified(DatabaseSql.PUBLIC, tables.get(i))
                    + (i == tables.size() - 1 ? ";" : ","));
        }
    }

    private static void createTables(Connection connection, OutputStream output, List<String> tables)
            throws IOException, SQLException {
        line(output, """
                DO $rst$
                BEGIN
                    IF EXISTS (SELECT 1 FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relkind = 'r') THEN
                        RAISE EXCEPTION 'Schema public already has tables. Use an empty database.';
                    END IF;
                END $rst$;""");
        List<String> all = new ArrayList<>(tables);
        all.add(DatabaseSql.HISTORY);
        for (String table : all) {
            line(output, "CREATE TABLE " + DatabaseSql.qualified(DatabaseSql.PUBLIC, table) + " (\n    "
                    + String.join(",\n    ", DatabaseSql.strings(connection, COLUMN_DEFINITIONS, table))
                    + "\n);");
        }
    }

    private static void copyTable(Connection connection, CopyManager copy, OutputStream output, String table)
            throws IOException, SQLException {
        String target = DatabaseSql.qualified(DatabaseSql.PUBLIC, table)
                + " (" + DatabaseSql.columnList(DatabaseSql.columns(connection, DatabaseSql.PUBLIC, table)) + ")";
        line(output, "COPY " + target + " FROM stdin;");
        copy.copyOut("COPY " + target + " TO STDOUT", output);
        line(output, BackupReader.END_OF_ROWS);
    }

    static String setvalStatement(String schema, SequenceState sequence) {
        return "SELECT setval(format('%I.%I', '" + schema + "', "
                + DatabaseSql.quoteLiteral(sequence.name()) + ")::regclass, "
                + sequence.value() + ", " + sequence.called() + ");";
    }

    private static void line(OutputStream output, String line) throws IOException {
        output.write(line.getBytes(StandardCharsets.UTF_8));
        output.write('\n');
    }
}
