package com.cmacgm.gbs.rst.api.admin.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import javax.sql.DataSource;

import org.springframework.stereotype.Repository;

/**
 * Restore history in its own schema, because a restore replaces {@code public}.
 * A run counts as running only while its connection holds the advisory lock, so
 * a stopped server never leaves the application read-only.
 */
@Repository
public class RestoreStore {

    static final String SCHEMA = "rst_admin";
    private static final String TABLE = SCHEMA + ".database_restore";
    private static final int LOCK_CLASS = 0x525354;
    private static final int LOCK_ID = 1;

    private static final String LOCK_HELD = """
            SELECT count(*) FROM pg_catalog.pg_locks
            WHERE locktype = 'advisory' AND granted AND objsubid = 2
              AND classid = %d AND objid = %d
              AND database = (SELECT oid FROM pg_catalog.pg_database WHERE datname = current_database())
            """.formatted(LOCK_CLASS, LOCK_ID);

    private final DataSource dataSource;

    /**
     * @param dataSource application database
     */
    public RestoreStore(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * What every request needs to know.
     *
     * @param running whether changes are paused
     * @param lastFinishedAt when {@code public} was last replaced, or null
     */
    public record Pulse(boolean running, Instant lastFinishedAt) {

        static final Pulse NONE = new Pulse(false, null);
    }

    /**
     * @return pause flag and last replacement
     */
    public Pulse pulse() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            if (!exists(connection)) {
                return Pulse.NONE;
            }
            Instant finished;
            try (PreparedStatement statement = connection.prepareStatement(
                            "SELECT max(finished_at) FROM " + TABLE + " WHERE state = 'COMPLETED'");
                    ResultSet row = statement.executeQuery()) {
                row.next();
                finished = instant(row, 1);
            }
            return new Pulse(running(connection), finished);
        }
    }

    /**
     * @return whether a restore is running now, on any server
     */
    public boolean running() {
        try (Connection connection = dataSource.getConnection()) {
            return DatabaseSql.isPostgreSQL(connection.getMetaData().getDatabaseProductName()) && running(connection);
        } catch (SQLException exception) {
            throw new IllegalStateException("Restore state could not be read", exception);
        }
    }

    static boolean running(Connection connection) throws SQLException {
        return DatabaseSql.number(connection, LOCK_HELD) > 0;
    }

    /**
     * Takes the restore lock until the connection closes.
     */
    static boolean tryLock(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT pg_try_advisory_lock(?, ?)")) {
            statement.setInt(1, LOCK_CLASS);
            statement.setInt(2, LOCK_ID);
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                return row.getBoolean(1);
            }
        }
    }

    static boolean exists(Connection connection) throws SQLException {
        return DatabaseSql.number(connection,
                "SELECT count(*) FROM pg_catalog.pg_tables WHERE schemaname = '" + SCHEMA
                        + "' AND tablename = 'database_restore'") > 0;
    }

    static void createTable(Connection connection) throws SQLException {
        if (exists(connection)) {
            return;
        }
        DatabaseSql.execute(connection, "CREATE SCHEMA IF NOT EXISTS " + SCHEMA);
        DatabaseSql.execute(connection, "CREATE TABLE IF NOT EXISTS " + TABLE + """
                 (
                    id UUID PRIMARY KEY,
                    action VARCHAR(20) NOT NULL,
                    state VARCHAR(20) NOT NULL,
                    step VARCHAR(20) NOT NULL,
                    tables_done INTEGER NOT NULL,
                    tables_total INTEGER NOT NULL,
                    environment VARCHAR(40),
                    backup_created_at TIMESTAMP WITH TIME ZONE,
                    kind VARCHAR(20),
                    version VARCHAR(50),
                    file_name VARCHAR(255),
                    actor_ccgid VARCHAR(64) NOT NULL,
                    actor_name VARCHAR(200),
                    started_at TIMESTAMP WITH TIME ZONE NOT NULL,
                    finished_at TIMESTAMP WITH TIME ZONE,
                    error TEXT
                )""");
    }

    static void insert(Connection connection, RestoreStatus run) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("INSERT INTO " + TABLE + """
                 (id, action, state, step, tables_done, tables_total, environment, backup_created_at, kind,
                  version, file_name, actor_ccgid, actor_name, started_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, clock_timestamp())""")) {
            statement.setObject(1, run.id());
            statement.setString(2, run.action());
            statement.setString(3, run.state());
            statement.setString(4, run.step().name());
            statement.setInt(5, run.tablesDone());
            statement.setInt(6, run.tablesTotal());
            statement.setString(7, run.environment());
            statement.setTimestamp(8, run.backupCreatedAt() == null ? null : Timestamp.from(run.backupCreatedAt()));
            statement.setString(9, run.kind() == null ? null : run.kind().name());
            statement.setString(10, run.version());
            statement.setString(11, run.fileName());
            statement.setString(12, run.actorCcgid());
            statement.setString(13, run.actorName());
            statement.executeUpdate();
        }
    }

    static void progress(Connection connection, UUID id, RestoreStatus.Step step, int tablesDone)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE " + TABLE + " SET step = ?, tables_done = ? WHERE id = ?")) {
            statement.setString(1, step.name());
            statement.setInt(2, tablesDone);
            statement.setObject(3, id);
            statement.executeUpdate();
        }
    }

    static void finish(Connection connection, UUID id, String state, String error) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE " + TABLE + " SET state = ?, error = ?, finished_at = clock_timestamp() WHERE id = ?")) {
            statement.setString(1, state);
            statement.setString(2, error);
            statement.setObject(3, id);
            statement.executeUpdate();
        }
    }

    /**
     * @return latest run, or null
     */
    static RestoreStatus latest(Connection connection) throws SQLException {
        return one(connection, "ORDER BY started_at DESC LIMIT 1");
    }

    /**
     * @return restore whose previous data is still kept, or null
     */
    static RestoreStatus latestCompletedRestore(Connection connection) throws SQLException {
        return one(connection, "WHERE state = 'COMPLETED' AND action = 'RESTORE' ORDER BY started_at DESC LIMIT 1");
    }

    private static RestoreStatus one(Connection connection, String tail) throws SQLException {
        if (!exists(connection)) {
            return null;
        }
        RestoreStatus run = read(connection, tail);
        if (run == null || !RestoreStatus.RUNNING.equals(run.state()) || running(connection)) {
            return run;
        }
        // The run may have finished between the two reads.
        run = read(connection, tail);
        return run != null && RestoreStatus.RUNNING.equals(run.state()) ? run.interrupted() : run;
    }

    private static RestoreStatus read(Connection connection, String tail) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT * FROM " + TABLE + " " + tail);
                ResultSet row = statement.executeQuery()) {
            if (!row.next()) {
                return null;
            }
            String kind = row.getString("kind");
            return new RestoreStatus(
                    row.getObject("id", UUID.class),
                    row.getString("action"),
                    row.getString("state"),
                    RestoreStatus.Step.valueOf(row.getString("step")),
                    row.getInt("tables_done"),
                    row.getInt("tables_total"),
                    row.getString("environment"),
                    instant(row, "backup_created_at"),
                    kind == null ? null : BackupKind.valueOf(kind),
                    row.getString("version"),
                    row.getString("file_name"),
                    row.getString("actor_ccgid"),
                    row.getString("actor_name"),
                    instant(row, "started_at"),
                    instant(row, "finished_at"),
                    row.getString("error"));
        }
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Instant instant(ResultSet row, int column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
