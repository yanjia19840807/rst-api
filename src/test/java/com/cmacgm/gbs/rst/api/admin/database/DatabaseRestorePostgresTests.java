package com.cmacgm.gbs.rst.api.admin.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.util.unit.DataSize;

/**
 * Full backup and restore on PostgreSQL. Needs an account that may create databases:
 * {@code RST_PG_TEST_URL=jdbc:postgresql://localhost:5432/postgres}, {@code RST_PG_TEST_USER},
 * {@code RST_PG_TEST_PASSWORD}. Each test creates and drops its own database and an owner
 * without superuser rights.
 */
@EnabledIfEnvironmentVariable(named = "RST_PG_TEST_URL", matches = ".+")
class DatabaseRestorePostgresTests {

    private static final RstPrincipal ADMIN =
            new RstPrincipal("S1", "Admin One", null, Set.of("ADMIN"), Set.of(), null);
    private static final String OLD_VERSION = "120";

    private final String name = "rst_it_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private String url;

    @BeforeEach
    void createDatabase() throws SQLException {
        String server = System.getenv("RST_PG_TEST_URL");
        url = server.substring(0, server.lastIndexOf('/') + 1) + name;
        try (Connection connection = server()) {
            DatabaseSql.execute(connection, "CREATE ROLE " + name + " LOGIN PASSWORD '" + name + "' NOSUPERUSER");
            DatabaseSql.execute(connection, "CREATE DATABASE " + name + " OWNER " + name);
        }
    }

    @AfterEach
    void dropDatabase() throws SQLException {
        try (Connection connection = server()) {
            DatabaseSql.execute(connection, "DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
            DatabaseSql.execute(connection, "DROP ROLE IF EXISTS " + name);
        }
    }

    @Test
    void restoresAndUndoesWithoutSuperuser() throws Exception {
        flyway("latest").migrate();
        execute("GRANT SELECT ON support_category TO PUBLIC");
        addAudit("before");
        addAudit("other-environment", "DATABASE");
        byte[] backup = backup(BackupKind.DATA);
        execute("DELETE FROM audit_event WHERE subject_ccgid = 'other-environment'");
        addAudit("after");
        addAudit("download", "DATABASE");

        DatabaseRestoreService service = service("latest");
        DatabaseRestoreService.Inspection inspection = service.inspect(new ByteArrayInputStream(backup));
        assertThat(inspection.problem()).isNull();
        assertThat(inspection.otherEnvironment()).isFalse();
        assertThatThrownBy(() -> service.start(new ByteArrayInputStream(backup), "b", "UAT", ADMIN))
                .hasMessageContaining("Type LOCAL");

        assertThat(run(service, backup).state()).isEqualTo("COMPLETED");
        assertThat(count("SELECT count(*) FROM audit_event WHERE subject_ccgid = 'before'")).isOne();
        assertThat(count("SELECT count(*) FROM audit_event WHERE subject_ccgid = 'after'")).isZero();
        assertThat(count("SELECT count(*) FROM audit_event WHERE entity_type = 'DATABASE' AND action = 'RESTORE' "
                + "AND object_name = 'backup.sql.gz' AND detail ->> 'note' LIKE 'Backup from LOCAL taken at %'"))
                .isOne();
        assertThat(count("SELECT count(*) FROM audit_event WHERE subject_ccgid = 'download'")).isOne();
        assertThat(count("SELECT count(*) FROM information_schema.role_table_grants "
                + "WHERE table_schema = 'public' AND table_name = 'support_category' AND grantee = 'PUBLIC'")).isOne();
        assertThat(flyway("latest").info().pending()).isEmpty();
        flyway("latest").validate();

        assertThat(service.overview().undoable()).isNotNull();
        assertThat(service.undo("LOCAL", ADMIN).state()).isEqualTo("COMPLETED");
        assertThat(count("SELECT count(*) FROM audit_event WHERE subject_ccgid = 'after'")).isOne();
        assertThat(count("SELECT count(*) FROM audit_event WHERE subject_ccgid = 'download'")).isOne();
        assertThat(count("SELECT count(*) FROM audit_event WHERE subject_ccgid = 'other-environment'")).isZero();
        assertThat(count("SELECT count(*) FROM audit_event WHERE entity_type = 'DATABASE' "
                + "AND action IN ('RESTORE', 'UNDO')")).isEqualTo(2);
        assertThat(service.overview().undoable()).isNull();
        assertThatThrownBy(() -> service.undo("LOCAL", ADMIN)).hasMessageContaining("no restore to undo");
    }

    @Test
    void upgradesAnOlderSchemaBackupAndRefusesAnOlderDataBackup() throws Exception {
        flyway(OLD_VERSION).migrate();
        addAudit("old");
        byte[] data = backup(BackupKind.DATA);
        byte[] schema = backup(BackupKind.SCHEMA_DATA);
        flyway("latest").migrate();
        execute("DELETE FROM audit_event");

        DatabaseRestoreService service = service("latest");
        assertThat(service.inspect(new ByteArrayInputStream(data)).problem()).contains("V" + OLD_VERSION);
        assertThatThrownBy(() -> service.start(new ByteArrayInputStream(data), "b", "LOCAL", ADMIN))
                .isInstanceOf(ApiException.class);

        assertThat(run(service, schema).state()).isEqualTo("COMPLETED");
        assertThat(count("SELECT count(*) FROM audit_event WHERE subject_ccgid = 'old'")).isOne();
        assertThat(flyway("latest").info().pending()).isEmpty();
    }

    @Test
    void aBrokenReferenceLeavesTheLiveDataAlone() throws Exception {
        flyway("latest").migrate();
        long keys = count("SELECT count(*) FROM pg_constraint WHERE contype = 'f'");
        execute("ALTER TABLE scenario DROP CONSTRAINT scenario_exercise_id_fkey");
        execute("INSERT INTO scenario (id, exercise_id, scenario_code, name, status) "
                + "VALUES (gen_random_uuid(), gen_random_uuid(), 'S1', 'orphan', 'DRAFT')");
        byte[] backup = backup(BackupKind.DATA);
        addAudit("live");

        RestoreStatus failed = run(service("latest"), backup);
        assertThat(failed.state()).isEqualTo("FAILED");
        assertThat(failed.error()).contains("Current data is unchanged");
        assertThat(count("SELECT count(*) FROM audit_event WHERE subject_ccgid = 'live'")).isOne();
        assertThat(count("SELECT count(*) FROM pg_constraint WHERE contype = 'f'")).isEqualTo(keys - 1);
        assertThat(count("SELECT count(*) FROM pg_namespace WHERE nspname IN ('rst_restore', 'rst_previous')")).isZero();
        assertThat(store().running()).isFalse();
    }

    @Test
    void onlyOneRestoreRunsAndAStoppedOneDoesNotPauseTheApplication() throws Exception {
        flyway("latest").migrate();
        byte[] backup = backup(BackupKind.DATA);
        DatabaseRestoreService service = service("latest");
        try (Connection other = connection()) {
            assertThat(RestoreStore.tryLock(other)).isTrue();
            assertThat(store().running()).isTrue();
            assertThatThrownBy(() -> service.start(new ByteArrayInputStream(backup), "b", "LOCAL", ADMIN))
                    .hasMessageContaining("already running");
            RestoreStore.createTable(other);
            RestoreStore.insert(other, new RestoreStatus(
                    UUID.randomUUID(), "RESTORE", "RUNNING", RestoreStatus.Step.LOAD, 0, 1, "LOCAL", null, null,
                    null, null, "S1", null, Instant.now(), null, null));
            assertThat(service.overview().latest().state()).isEqualTo("RUNNING");
        }
        assertThat(store().pulse().running()).isFalse();
        assertThat(service.overview().latest().state()).isEqualTo("FAILED");
    }

    @Test
    void anApplicationUpgradeDropsTheKeptData() throws Exception {
        flyway(OLD_VERSION).migrate();
        execute("CREATE SCHEMA rst_previous");
        execute("CREATE TABLE rst_previous.toolkit (id uuid)");

        new RestoreMigrationConfig().restoreAwareMigration().migrate(flyway("latest"));
        assertThat(count("SELECT count(*) FROM pg_namespace WHERE nspname = 'rst_previous'")).isZero();
        assertThat(flyway("latest").info().pending()).isEmpty();

        execute("CREATE SCHEMA rst_previous");
        new RestoreMigrationConfig().restoreAwareMigration().migrate(flyway("latest"));
        assertThat(count("SELECT count(*) FROM pg_namespace WHERE nspname = 'rst_previous'")).isOne();
    }

    private RestoreStatus run(DatabaseRestoreService service, byte[] backup) throws InterruptedException {
        service.start(new ByteArrayInputStream(backup), "backup.sql.gz", "LOCAL", ADMIN);
        Instant deadline = Instant.now().plus(Duration.ofMinutes(2));
        while (Instant.now().isBefore(deadline)) {
            RestoreStatus latest = service.overview().latest();
            if (!"RUNNING".equals(latest.state())) {
                return latest;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("restore did not finish");
    }

    private byte[] backup(BackupKind kind) throws Exception {
        DatabaseBackupService service = new DatabaseBackupService(dataSource(), environment(), Clock.systemUTC());
        service.requireAvailable(kind);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        service.write(bytes, kind, "S1");
        return bytes.toByteArray();
    }

    private DatabaseRestoreService service(String version) {
        @SuppressWarnings("unchecked")
        ObjectProvider<Flyway> flyway = mock(ObjectProvider.class);
        when(flyway.getObject()).thenReturn(flyway(version));
        RunningSyncs syncs = mock(RunningSyncs.class);
        return new DatabaseRestoreService(dataSource(), details(), flyway, properties(), environment(), syncs);
    }

    private static DatabaseProperties properties() {
        return new DatabaseProperties(true, "", DataSize.ofMegabytes(10), DataSize.ofMegabytes(100));
    }

    private DatabaseEnvironment environment() {
        return new DatabaseEnvironment(properties(), details(), "UAT");
    }

    private RestoreStore store() {
        return new RestoreStore(dataSource());
    }

    private JdbcConnectionDetails details() {
        return new JdbcConnectionDetails() {
            @Override
            public String getUsername() {
                return name;
            }

            @Override
            public String getPassword() {
                return name;
            }

            @Override
            public String getJdbcUrl() {
                return url;
            }
        };
    }

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(url, name, name).locations("classpath:db/migration").target(target).load();
    }

    private DriverManagerDataSource dataSource() {
        return new DriverManagerDataSource(url, name, name);
    }

    private void addAudit(String subject) throws SQLException {
        addAudit(subject, "TOOLKIT");
    }

    private void addAudit(String subject, String type) throws SQLException {
        execute("INSERT INTO audit_event (id, entity_type, entity_id, action, subject_ccgid, actor_ccgid, occurred_at) "
                + "VALUES (gen_random_uuid(), '" + type + "', gen_random_uuid(), 'CREATE', '" + subject + "', 'S1', now())");
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = connection()) {
            DatabaseSql.execute(connection, sql);
        }
    }

    private long count(String sql) throws SQLException {
        try (Connection connection = connection()) {
            return DatabaseSql.number(connection, sql);
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(url, name, name);
    }

    private static Connection server() throws SQLException {
        return DriverManager.getConnection(
                System.getenv("RST_PG_TEST_URL"),
                System.getenv("RST_PG_TEST_USER"),
                System.getenv("RST_PG_TEST_PASSWORD"));
    }
}
