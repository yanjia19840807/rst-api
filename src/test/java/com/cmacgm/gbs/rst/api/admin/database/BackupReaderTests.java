package com.cmacgm.gbs.rst.api.admin.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import com.cmacgm.gbs.rst.api.admin.database.BackupManifest.Migration;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import org.junit.jupiter.api.Test;

class BackupReaderTests {

    private static final long LIMIT = 1_000_000;

    @Test
    void readsRowsAndNeverHandsOverOtherSql() throws IOException {
        List<String> seen = new ArrayList<>();
        try (BackupReader reader = reader(gzip(file(2, """
                DROP TABLE public.toolkit;
                COPY public."toolkit" ("id", "odd""name") FROM stdin;
                1\tone
                2\tCOPY public."x" ("a") FROM stdin;
                \\.
                """)))) {
            reader.readTables(new BackupReader.Handler() {
                @Override
                public void begin(String table, List<String> columns) {
                    seen.add(table + columns);
                }

                @Override
                public void row(byte[] bytes, int size) {
                    seen.add(new String(bytes, 0, size, StandardCharsets.UTF_8));
                }

                @Override
                public void end() {
                    seen.add("end");
                }
            });
        }
        assertThat(seen).containsExactly(
                "toolkit[id, odd\"name]", "1\tone\n", "2\tCOPY public.\"x\" (\"a\") FROM stdin;\n", "end");
    }

    @Test
    void acceptsAnUncompressedFile() throws IOException {
        try (BackupReader reader = reader(file(0, "COPY public.\"toolkit\" (\"id\") FROM stdin;\n\\.\n")
                .getBytes(StandardCharsets.UTF_8))) {
            assertThat(reader.manifest().environment()).isEqualTo("UAT");
            reader.readTables(BackupReader.DISCARD);
        }
    }

    @Test
    void rejectsAFileThatDoesNotMatchItsManifest() {
        assertInvalid(file(2, "COPY public.\"toolkit\" (\"id\") FROM stdin;\n1\n\\.\n"), "1 rows instead of 2");
        assertInvalid(file(1, "COPY public.\"other\" (\"id\") FROM stdin;\n1\n\\.\n"), "unexpected table other");
        assertInvalid(file(1, "COPY public.\"toolkit\" (\"id\") FROM stdin;\n1\n"), "incomplete");
        assertInvalid(file(1, ""), "incomplete");
        assertInvalid(
                file(1, "COPY public.\"toolkit\" (\"id\") FROM stdin;\n1\n\\.\n").replace(BackupReader.COMPLETE, ""),
                "incomplete");
    }

    @Test
    void explainsForeignAndOldFiles() {
        assertInvalid("PK something", "not an RST backup");
        assertInvalid(BackupReader.TITLE + "\n-- Generated at 2026-01-01\n", "older version of this page");
        assertInvalid(BackupReader.TITLE + "\n" + BackupReader.MANIFEST_PREFIX + "{\"format\":3}\n", "not supported");
        assertInvalid(BackupReader.TITLE + "\n" + BackupReader.MANIFEST_PREFIX + "{oops\n", "damaged");
    }

    @Test
    void stopsAtTheSizeLimit() {
        assertThatThrownBy(() -> new BackupReader(
                        new ByteArrayInputStream(file(0, "").getBytes(StandardCharsets.UTF_8)), 10))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("too large");
    }

    @Test
    void namesTheReasonAVersionCannotBeRestored() {
        List<Migration> application = List.of(new Migration("1", 11), new Migration("2", 22));
        assertThat(problem(BackupKind.DATA, application, "2", application)).isNull();
        assertThat(problem(BackupKind.SCHEMA_DATA, application.subList(0, 1), "2", application)).isNull();
        assertThat(problem(BackupKind.DATA, application.subList(0, 1), "2", application))
                .contains("V1", "V2", "Schema + data");
        assertThat(problem(BackupKind.SCHEMA_DATA, application, "1", application.subList(0, 1)))
                .contains("newer than this application");
        assertThat(problem(BackupKind.SCHEMA_DATA, List.of(new Migration("1", 99)), "2", application))
                .contains("different build");
    }

    @Test
    void callsADatabaseOnThisComputerLocal() {
        assertThat(DatabaseEnvironment.resolve("", "jdbc:postgresql://localhost:5432/rst", "UAT")).isEqualTo("LOCAL");
        assertThat(DatabaseEnvironment.resolve("", "jdbc:postgresql://db.internal:5432/rst", "UAT")).isEqualTo("UAT");
        assertThat(DatabaseEnvironment.resolve("sit", "jdbc:postgresql://localhost/rst", "UAT")).isEqualTo("SIT");
    }

    @Test
    void signsOutSessionsFromBeforeTheRestore() {
        Instant finished = Instant.parse("2026-12-25T08:00:00Z");
        assertThat(RestoreGuardFilter.outdated(finished.toEpochMilli() - 1, finished)).isTrue();
        assertThat(RestoreGuardFilter.outdated(finished.toEpochMilli() + 1, finished)).isFalse();
        assertThat(RestoreGuardFilter.outdated(0, null)).isFalse();
    }

    private static String problem(
            BackupKind kind, List<Migration> backup, String current, List<Migration> application) {
        return DatabaseRestoreService.versionProblem(manifest(kind, backup, 0), current, application);
    }

    private static BackupManifest manifest(BackupKind kind, List<Migration> migrations, long rows) {
        return new BackupManifest(
                BackupManifest.FORMAT, kind, "UAT", Instant.parse("2026-12-24T10:00:00Z"), "S1",
                migrations.getLast().version(), migrations, Map.of("toolkit", rows), List.of());
    }

    private static String file(long rows, String body) {
        return BackupReader.TITLE + "\n" + BackupReader.MANIFEST_PREFIX
                + BackupReader.json(manifest(BackupKind.DATA, List.of(new Migration("1", null)), rows)) + "\n"
                + body + BackupReader.COMPLETE + "\n";
    }

    private static void assertInvalid(String content, String reason) {
        assertThatThrownBy(() -> {
            try (BackupReader reader = reader(content.getBytes(StandardCharsets.UTF_8))) {
                reader.readTables(BackupReader.DISCARD);
            }
        }).isInstanceOf(ApiException.class).hasMessageContaining(reason);
    }

    private static BackupReader reader(byte[] bytes) throws IOException {
        return new BackupReader(new ByteArrayInputStream(bytes), LIMIT);
    }

    private static byte[] gzip(String content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }
}
