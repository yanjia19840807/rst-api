package com.cmacgm.gbs.rst.api.admin.database;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Description of a backup, stored as one comment line at the top of the file.
 *
 * @param format file format, {@link #FORMAT}
 * @param kind content of the file
 * @param environment environment the backup came from
 * @param createdAt when the backup was taken
 * @param createdBy CCGID that downloaded it
 * @param version database version, the last applied Flyway version
 * @param migrations applied Flyway versions in order
 * @param tables row count per table, without the Flyway history
 * @param sequences sequence positions
 */
public record BackupManifest(
        int format,
        BackupKind kind,
        String environment,
        Instant createdAt,
        String createdBy,
        String version,
        List<Migration> migrations,
        Map<String, Long> tables,
        List<SequenceState> sequences) {

    public static final int FORMAT = 2;

    /**
     * @param version Flyway version
     * @param checksum Flyway checksum
     */
    public record Migration(String version, Integer checksum) {
    }

    /**
     * @param name sequence name
     * @param value last value, or the start value when unused
     * @param called whether {@code value} was already handed out
     */
    public record SequenceState(String name, long value, boolean called) {
    }

    boolean complete() {
        return kind != null
                && createdAt != null
                && version != null
                && migrations != null
                && !migrations.isEmpty()
                && tables != null
                && !tables.isEmpty()
                && sequences != null;
    }
}
