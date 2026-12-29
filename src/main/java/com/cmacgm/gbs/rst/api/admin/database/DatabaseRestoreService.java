package com.cmacgm.gbs.rst.api.admin.database;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import com.cmacgm.gbs.rst.api.admin.database.BackupManifest.Migration;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.logging.RequestId;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Checks an uploaded backup, and replaces this database with it on confirmation.
 */
@Service
public class DatabaseRestoreService {

    private static final Logger log = LoggerFactory.getLogger(DatabaseRestoreService.class);

    /** Tables an administrator recognizes, compared before the restore. */
    private static final Map<String, String> COMPARED = compared();

    /** A view keeps pointing at the replaced tables, so the exchange would break it. */
    private static final String VIEWS = """
            SELECT DISTINCT v.oid::regclass::text
            FROM pg_catalog.pg_depend d
            JOIN pg_catalog.pg_rewrite r ON r.oid = d.objid
            JOIN pg_catalog.pg_class v ON v.oid = r.ev_class
            JOIN pg_catalog.pg_class t ON t.oid = d.refobjid
            WHERE d.classid = 'pg_rewrite'::regclass AND t.relnamespace = 'public'::regnamespace AND v.oid <> t.oid
            ORDER BY 1
            """;

    private static final String MISSING_PRIVILEGES = """
            SELECT count(*) FROM (
                SELECT 1 WHERE NOT has_database_privilege(current_database(), 'CREATE')
                            OR NOT has_database_privilege(current_database(), 'TEMP')
                            OR NOT has_schema_privilege('public', 'CREATE')
                UNION ALL
                SELECT 1 FROM pg_catalog.pg_class c
                WHERE c.relnamespace = 'public'::regnamespace AND c.relkind IN ('r', 'p')
                  AND NOT pg_has_role(c.relowner, 'USAGE')
            ) missing
            """;

    private final DataSource dataSource;
    private final JdbcConnectionDetails database;
    private final ObjectProvider<Flyway> flyway;
    private final DatabaseProperties properties;
    private final DatabaseEnvironment environment;
    private final RunningSyncs syncs;

    /**
     * @param dataSource application database
     * @param database address of the same database, for connections outside the pool
     * @param flyway migrations of this application
     * @param properties restore switch and size limits
     * @param environment name typed to confirm
     * @param syncs source syncs that must finish first
     */
    public DatabaseRestoreService(
            DataSource dataSource,
            JdbcConnectionDetails database,
            ObjectProvider<Flyway> flyway,
            DatabaseProperties properties,
            DatabaseEnvironment environment,
            RunningSyncs syncs) {
        this.dataSource = dataSource;
        this.database = database;
        this.flyway = flyway;
        this.properties = properties;
        this.environment = environment;
        this.syncs = syncs;
    }

    /**
     * State of the Database page.
     *
     * @param environment current environment
     * @param version current database version, or null
     * @param restoreEnabled whether restore is offered here
     * @param latest latest run, or null
     * @param undoable restore that can be undone, or null
     */
    public record Overview(
            String environment,
            String version,
            boolean restoreEnabled,
            RestoreStatus latest,
            RestoreStatus undoable) {
    }

    /**
     * Result of checking a file.
     *
     * @param environment where the backup came from
     * @param createdAt when it was taken
     * @param createdBy who took it
     * @param kind content
     * @param version database version in the file
     * @param currentVersion database version here
     * @param otherEnvironment whether it came from another environment
     * @param problem why it cannot be restored, or null
     * @param counts rows now and in the backup
     */
    public record Inspection(
            String environment,
            Instant createdAt,
            String createdBy,
            BackupKind kind,
            String version,
            String currentVersion,
            boolean otherEnvironment,
            String problem,
            List<Count> counts) {
    }

    /**
     * @param label what is counted
     * @param current rows in this database
     * @param backup rows in the backup, or null when that version had no such table
     */
    public record Count(String label, long current, Long backup) {
    }

    /**
     * @return page state
     */
    public Overview overview() {
        try (Connection connection = dataSource.getConnection()) {
            if (!DatabaseSql.isPostgreSQL(connection.getMetaData().getDatabaseProductName())) {
                return new Overview(environment.name(), null, false, null, null);
            }
            RestoreStatus undoable = DatabaseSql.schemaExists(connection, RestoreEngine.PREVIOUS)
                    ? RestoreStore.latestCompletedRestore(connection)
                    : null;
            return new Overview(
                    environment.name(),
                    currentVersion(connection),
                    properties.restoreEnabled(),
                    RestoreStore.latest(connection),
                    undoable);
        } catch (SQLException exception) {
            throw failed("Database state could not be read.", exception);
        }
    }

    /**
     * Reads the whole file without changing any data.
     *
     * @param upload file content
     * @return what it holds and whether it can be restored
     */
    public Inspection inspect(InputStream upload) {
        requireEnabled();
        Path file = spool(upload);
        try {
            return inspect(file);
        } finally {
            delete(file);
        }
    }

    /**
     * Starts the restore in the background.
     *
     * @param upload the checked file
     * @param fileName name shown in the history
     * @param confirmation typed environment name
     * @param actor signed-in admin
     * @return running state
     */
    public RestoreStatus start(InputStream upload, String fileName, String confirmation, RstPrincipal actor) {
        requireEnabled();
        requireConfirmed(confirmation);
        syncs.requireIdle(actor);
        Path file = spool(upload);
        boolean started = false;
        try {
            Inspection inspection = inspect(file);
            if (inspection.problem() != null) {
                throw new ApiException(HttpStatus.CONFLICT, "backup-not-restorable", inspection.problem());
            }
            RestoreStatus run = new RestoreStatus(
                    UUID.randomUUID(),
                    RestoreStatus.RESTORE,
                    RestoreStatus.RUNNING,
                    RestoreStatus.Step.PREPARE,
                    0,
                    tables(file),
                    inspection.environment(),
                    inspection.createdAt(),
                    inspection.kind(),
                    inspection.version(),
                    shorten(fileName, 255),
                    actor.realCcgid(),
                    shorten(actor.actorDisplayName(), 200),
                    Instant.now(),
                    null,
                    null);
            Connection connection = begin(run);
            Thread.ofVirtual().name("database-restore").start(RequestId.carry(() -> restore(connection, run, file)));
            started = true;
            return run;
        } finally {
            if (!started) {
                delete(file);
            }
        }
    }

    /**
     * Puts the data from before the last restore back.
     *
     * @param confirmation typed environment name
     * @param actor signed-in admin
     * @return finished run
     */
    public RestoreStatus undo(String confirmation, RstPrincipal actor) {
        requireEnabled();
        requireConfirmed(confirmation);
        syncs.requireIdle(actor);
        RestoreStatus undone = overview().undoable();
        if (undone == null) {
            throw new ApiException(HttpStatus.CONFLICT, "restore-nothing-to-undo", "There is no restore to undo.");
        }
        RestoreStatus run = new RestoreStatus(
                UUID.randomUUID(),
                RestoreStatus.UNDO,
                RestoreStatus.RUNNING,
                RestoreStatus.Step.SWITCH,
                0,
                0,
                environment.name(),
                null,
                null,
                null,
                null,
                actor.realCcgid(),
                shorten(actor.actorDisplayName(), 200),
                Instant.now(),
                null,
                null);
        try (Connection connection = begin(run)) {
            try {
                engine(connection).undo(run, undone);
            } catch (SQLException exception) {
                RestoreStore.finish(connection, run.id(), RestoreStatus.FAILED, "The undo failed. Current data is unchanged.");
                throw exception;
            }
            log.warn("Database restore {} undone by {}", undone.id(), run.actorCcgid());
            return RestoreStore.latest(connection);
        } catch (SQLException exception) {
            throw failed("The undo failed. Current data is unchanged.", exception);
        }
    }

    private void restore(Connection connection, RestoreStatus run, Path file) {
        long started = System.nanoTime();
        log.warn("Database restore {} started by {}: {} {} from {}",
                run.id(), run.actorCcgid(), run.kind(), run.version(), run.environment());
        try (connection) {
            RestoreEngine engine = engine(connection);
            try {
                engine.prepare(run.version());
                RestoreStore.progress(connection, run.id(), RestoreStatus.Step.LOAD, 0);
                engine.load(file, properties.maxRestoredSize().toBytes(), done -> RestoreStore.progress(
                        connection,
                        run.id(),
                        done == run.tablesTotal() ? RestoreStatus.Step.CHECK : RestoreStatus.Step.LOAD,
                        done));
                engine.upgrade();
                RestoreStore.progress(connection, run.id(), RestoreStatus.Step.SWITCH, run.tablesTotal());
                engine.replace(run);
                log.warn("Database restore {} finished in {} ms",
                        run.id(), (System.nanoTime() - started) / 1_000_000L);
            } catch (Exception exception) {
                log.error("Database restore {} failed", run.id(), exception);
                String reason = exception instanceof ApiException known
                        ? known.getMessage() + " "
                        : "The restore failed. The server log has the reason. ";
                try {
                    engine.discard();
                } finally {
                    RestoreStore.finish(
                            connection, run.id(), RestoreStatus.FAILED, reason + "Current data is unchanged.");
                }
            }
        } catch (SQLException exception) {
            log.error("Database restore {} could not record its result", run.id(), exception);
        } finally {
            delete(file);
        }
    }

    /**
     * Opens the connection that holds the restore lock. Closing it ends the run.
     */
    private Connection begin(RestoreStatus run) {
        Connection connection = null;
        boolean started = false;
        try {
            connection = DriverManager.getConnection(
                    database.getJdbcUrl(), database.getUsername(), database.getPassword());
            if (!RestoreStore.tryLock(connection)) {
                throw new ApiException(
                        HttpStatus.CONFLICT, "restore-running", "A restore is already running.");
            }
            RestoreStore.createTable(connection);
            RestoreStore.insert(connection, run);
            started = true;
            return connection;
        } catch (SQLException exception) {
            throw failed("The restore could not be started.", exception);
        } finally {
            if (!started && connection != null) {
                close(connection);
            }
        }
    }

    private RestoreEngine engine(Connection connection) {
        return new RestoreEngine(
                connection,
                flyway.getObject().getConfiguration(),
                database.getJdbcUrl(),
                database.getUsername(),
                database.getPassword());
    }

    private Inspection inspect(Path file) {
        try (InputStream raw = Files.newInputStream(file);
                BackupReader reader = new BackupReader(raw, properties.maxRestoredSize().toBytes());
                Connection connection = dataSource.getConnection()) {
            BackupManifest manifest = reader.manifest();
            reader.readTables(BackupReader.DISCARD);
            String current = currentVersion(connection);
            String problem = versionProblem(manifest, current, applicationMigrations());
            if (problem == null) {
                problem = databaseProblem(connection);
            }
            return new Inspection(
                    manifest.environment(),
                    manifest.createdAt(),
                    manifest.createdBy(),
                    manifest.kind(),
                    manifest.version(),
                    current,
                    !environment.name().equals(manifest.environment()),
                    problem,
                    counts(connection, manifest));
        } catch (IOException exception) {
            log.warn("Uploaded backup could not be read: {}", exception.toString());
            throw BackupReader.invalid("The backup file is damaged or incomplete. Download the backup again.");
        } catch (SQLException exception) {
            throw failed("The backup could not be checked.", exception);
        }
    }

    /**
     * @return why this version cannot be restored, or null
     */
    static String versionProblem(BackupManifest manifest, String current, List<Migration> application) {
        List<Migration> backup = manifest.migrations();
        for (int i = 0; i < backup.size(); i++) {
            if (i >= application.size()) {
                return "This backup is from database version V" + manifest.version() + ", newer than this application (V"
                        + application.getLast().version() + "). Deploy the newer application first.";
            }
            if (!backup.get(i).equals(application.get(i))) {
                return "This backup was made by a different build: migration V" + backup.get(i).version()
                        + " does not match this application.";
            }
        }
        if (manifest.kind() == BackupKind.DATA && !manifest.version().equals(current)) {
            return "This Data backup is from database version V" + manifest.version() + ", and this database is V"
                    + current + ". Use a Schema + data backup instead.";
        }
        return null;
    }

    private static String databaseProblem(Connection connection) throws SQLException {
        if (DatabaseSql.number(connection, MISSING_PRIVILEGES) > 0) {
            return "The database account of this application may not create schemas or does not own every table. "
                    + "Ask the database administrator to grant this first.";
        }
        List<String> views = DatabaseSql.strings(connection, VIEWS);
        return views.isEmpty()
                ? null
                : "Database views use these tables and would break: " + String.join(", ", views) + ".";
    }

    private List<Migration> applicationMigrations() {
        List<Migration> known = new ArrayList<>();
        Arrays.stream(flyway.getObject().info().all())
                .filter(info -> info.getVersion() != null && info.getState().isResolved())
                .map(DatabaseRestoreService::migration)
                .forEach(known::add);
        return known;
    }

    private static Migration migration(MigrationInfo info) {
        return new Migration(info.getVersion().getVersion(), info.getChecksum());
    }

    private static String currentVersion(Connection connection) throws SQLException {
        List<String> versions = DatabaseSql.strings(connection, """
                SELECT version FROM public.flyway_schema_history
                WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1""");
        return versions.isEmpty() ? null : versions.getFirst();
    }

    private static List<Count> counts(Connection connection, BackupManifest manifest) throws SQLException {
        List<Count> counts = new ArrayList<>();
        for (Map.Entry<String, String> table : COMPARED.entrySet()) {
            counts.add(new Count(
                    table.getValue(),
                    DatabaseSql.number(connection, "SELECT count(*) FROM "
                            + DatabaseSql.qualified(DatabaseSql.PUBLIC, table.getKey())),
                    manifest.tables().get(table.getKey())));
        }
        return counts;
    }

    private static Map<String, String> compared() {
        Map<String, String> tables = new LinkedHashMap<>();
        tables.put("toolkit", "Toolkits");
        tables.put("rst_exercise", "Exercises");
        tables.put("tms_session", "TMS sessions");
        tables.put("process_instance", "Approvals");
        tables.put("rst_delegation", "Delegations");
        return tables;
    }

    private int tables(Path file) {
        try (InputStream raw = Files.newInputStream(file);
                BackupReader reader = new BackupReader(raw, properties.maxRestoredSize().toBytes())) {
            return reader.manifest().tables().size();
        } catch (IOException exception) {
            throw BackupReader.invalid("The backup file is damaged or incomplete. Download the backup again.");
        }
    }

    private Path spool(InputStream upload) {
        long limit = properties.maxUploadSize().toBytes();
        Path file = null;
        boolean complete = false;
        try {
            file = Files.createTempFile("rst-restore-", ".sql.gz");
            try (OutputStream output = Files.newOutputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                long total = 0;
                int read;
                while ((read = upload.read(buffer)) != -1) {
                    total += read;
                    if (total > limit) {
                        throw new ApiException(
                                HttpStatus.CONTENT_TOO_LARGE, "backup-too-large", "The backup file is too large.");
                    }
                    output.write(buffer, 0, read);
                }
            }
            complete = true;
            return file;
        } catch (IOException exception) {
            log.warn("Backup upload failed: {}", exception.toString());
            throw new ApiException(HttpStatus.BAD_REQUEST, "backup-upload-failed", "The upload did not finish. Try again.");
        } finally {
            if (!complete) {
                delete(file);
            }
        }
    }

    private void requireEnabled() {
        if (!properties.restoreEnabled()) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN, "restore-disabled", "Restore is turned off in " + environment.name() + ".");
        }
    }

    private void requireConfirmed(String confirmation) {
        if (confirmation == null || !environment.name().equals(confirmation.trim())) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "restore-not-confirmed",
                    "Type " + environment.name() + " to confirm.");
        }
    }

    private static ApiException failed(String detail, SQLException exception) {
        log.error(detail, exception);
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "restore-failed", detail);
    }

    private static String shorten(String value, int length) {
        return value == null || value.length() <= length ? value : value.substring(0, length);
    }

    private static void close(Connection connection) {
        try {
            connection.close();
        } catch (SQLException exception) {
            log.warn("Restore connection could not be closed", exception);
        }
    }

    private static void delete(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException exception) {
            log.warn("Temporary backup file could not be deleted: {}", file, exception);
        }
    }
}
