package com.cmacgm.gbs.rst.api.admin.backup;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.sql.DataSource;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Streams a plain-SQL snapshot of schema {@code public}. Restore replaces that schema's data.
 */
@Service
public class DatabaseBackupService {

    private static final Logger log = LoggerFactory.getLogger(DatabaseBackupService.class);
    private static final String SCHEMA = "public";

    private static final String TABLES = """
            SELECT c.relname, a.attname
            FROM pg_class c
            JOIN pg_namespace n ON n.oid = c.relnamespace
            JOIN pg_attribute a ON a.attrelid = c.oid
            WHERE n.nspname = 'public'
              AND c.relkind IN ('r', 'p')
              AND NOT c.relispartition
              AND a.attnum > 0
              AND NOT a.attisdropped
              AND a.attgenerated = ''
            ORDER BY c.relname, a.attnum
            """;

    private static final String SEQUENCES = """
            SELECT sequencename, start_value, last_value
            FROM pg_sequences
            WHERE schemaname = 'public'
            ORDER BY sequencename
            """;

    private final DataSource dataSource;

    /**
     * @param dataSource application database
     */
    public DatabaseBackupService(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Rejects a backup when the connected database is not PostgreSQL.
     */
    public void requirePostgreSQL() {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            if (!isPostgreSQL(product)) {
                throw new ApiException(
                        HttpStatus.NOT_IMPLEMENTED,
                        "backup-requires-postgresql",
                        "Database backup is available only for PostgreSQL.");
            }
        } catch (SQLException exception) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "backup-failed",
                    "Database backup could not be started.");
        }
    }

    /**
     * Writes a {@code psql} script. The caller keeps {@code output} open.
     *
     * @param output download stream
     * @param actor signed-in CCGID, for the log only
     * @throws IOException when the snapshot cannot be read or written
     */
    public void write(OutputStream output, String actor) throws IOException {
        long started = System.nanoTime();
        String who = actor == null || actor.isBlank() ? "unknown" : actor;
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            Map<String, List<String>> tables = tables(connection);
            List<SequenceState> sequences = sequences(connection);
            String database = connection.getCatalog();
            String version = connection.getMetaData().getDatabaseProductVersion();
            log.info("Database backup started by {} ({} tables)", who, tables.size());
            writeScript(connection, output, tables, sequences, database, version);
            connection.commit();
        } catch (SQLException exception) {
            throw new IOException("Database backup failed", exception);
        }
        log.info("Database backup finished by {} in {} ms", who, (System.nanoTime() - started) / 1_000_000L);
    }

    private void writeScript(
            Connection connection,
            OutputStream output,
            Map<String, List<String>> tables,
            List<SequenceState> sequences,
            String database,
            String version) throws IOException, SQLException {
        writeLine(output, "-- RST database backup");
        writeLine(output, "-- Generated at " + Instant.now());
        writeLine(output, "-- Source database: " + (database == null ? "" : database));
        writeLine(output, "-- PostgreSQL " + (version == null ? "" : version));
        writeLine(output, "-- Restore replaces every table in schema public.");
        writeLine(output, "-- Run as a local PostgreSQL superuser, on a database migrated by the same application version:");
        writeLine(output, "--   psql -v ON_ERROR_STOP=1 -d rst -f rst-backup.sql");
        writeLine(output, "-- A complete file ends with: RST backup complete");
        writeLine(output, "SET client_encoding = 'UTF8';");
        writeLine(output, "BEGIN;");
        writeLine(output, "SET session_replication_role = replica;");
        if (!tables.isEmpty()) {
            writeLine(output, "TRUNCATE TABLE");
            int index = 0;
            for (String table : tables.keySet()) {
                index++;
                String comma = index == tables.size() ? "" : ",";
                writeLine(output, "    " + qualified(table) + comma);
            }
            writeLine(output, "    RESTART IDENTITY CASCADE;");
        }
        CopyManager copy = connection.unwrap(PGConnection.class).getCopyAPI();
        for (Map.Entry<String, List<String>> table : tables.entrySet()) {
            if (table.getValue().isEmpty()) {
                continue;
            }
            String columnList = columnList(table.getValue());
            writeLine(output, "COPY " + qualified(table.getKey()) + " (" + columnList + ") FROM stdin;");
            copy.copyOut(
                    "COPY " + qualified(table.getKey()) + " (" + columnList + ") TO STDOUT",
                    output);
            writeLine(output, "\\.");
        }
        for (SequenceState sequence : sequences) {
            writeLine(output, setvalStatement(sequence.name(), sequence.value(), sequence.called()));
        }
        writeLine(output, "SET session_replication_role = DEFAULT;");
        writeLine(output, "COMMIT;");
        writeLine(output, "-- RST backup complete");
        output.flush();
    }

    private static Map<String, List<String>> tables(Connection connection) throws SQLException {
        Map<String, List<String>> tables = new LinkedHashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(TABLES)) {
            while (rows.next()) {
                tables.computeIfAbsent(rows.getString(1), ignored -> new ArrayList<>()).add(rows.getString(2));
            }
        }
        return tables;
    }

    private static List<SequenceState> sequences(Connection connection) throws SQLException {
        List<SequenceState> sequences = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(SEQUENCES)) {
            while (rows.next()) {
                String name = rows.getString("sequencename");
                long start = rows.getLong("start_value");
                long last = rows.getLong("last_value");
                if (rows.wasNull()) {
                    sequences.add(new SequenceState(name, start, false));
                } else {
                    sequences.add(new SequenceState(name, last, true));
                }
            }
        }
        return sequences;
    }

    static boolean isPostgreSQL(String product) {
        return product != null && product.toLowerCase(Locale.ROOT).contains("postgresql");
    }

    static String quoteIdent(String name) {
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    static String quoteLiteral(String value) {
        return value.replace("'", "''");
    }

    static String setvalStatement(String sequence, long value, boolean called) {
        return "SELECT setval(format('%I.%I', 'public', '"
                + quoteLiteral(sequence)
                + "')::regclass, "
                + value
                + ", "
                + called
                + ");";
    }

    private static String qualified(String table) {
        return SCHEMA + "." + quoteIdent(table);
    }

    private static String columnList(List<String> columns) {
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                list.append(", ");
            }
            list.append(quoteIdent(columns.get(i)));
        }
        return list.toString();
    }

    private static void writeLine(OutputStream output, String line) throws IOException {
        output.write(line.getBytes(StandardCharsets.UTF_8));
        output.write('\n');
    }

    private record SequenceState(String name, long value, boolean called) {
    }
}
