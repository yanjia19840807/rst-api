package com.cmacgm.gbs.rst.api.admin.database;

import java.time.Instant;
import java.util.UUID;

/**
 * One restore, or one undo of a restore.
 *
 * @param id run id
 * @param action {@code RESTORE} or {@code UNDO}
 * @param state {@code RUNNING}, {@code COMPLETED}, or {@code FAILED}
 * @param step current step while running
 * @param tablesDone loaded tables
 * @param tablesTotal tables in the backup
 * @param environment environment the backup came from
 * @param backupCreatedAt when the backup was taken
 * @param kind backup content
 * @param version database version in the backup
 * @param fileName uploaded file name
 * @param actorCcgid who started it
 * @param actorName who started it
 * @param startedAt start
 * @param finishedAt end, or null while running
 * @param error what went wrong, or null
 */
public record RestoreStatus(
        UUID id,
        String action,
        String state,
        Step step,
        int tablesDone,
        int tablesTotal,
        String environment,
        Instant backupCreatedAt,
        BackupKind kind,
        String version,
        String fileName,
        String actorCcgid,
        String actorName,
        Instant startedAt,
        Instant finishedAt,
        String error) {

    public static final String RESTORE = "RESTORE";
    public static final String UNDO = "UNDO";
    public static final String RUNNING = "RUNNING";
    public static final String COMPLETED = "COMPLETED";
    public static final String FAILED = "FAILED";

    /** Restore steps in order. */
    public enum Step {
        PREPARE,
        LOAD,
        CHECK,
        SWITCH
    }

    RestoreStatus interrupted() {
        return new RestoreStatus(
                id, action, FAILED, step, tablesDone, tablesTotal, environment, backupCreatedAt, kind, version,
                fileName, actorCcgid, actorName, startedAt, finishedAt,
                "The server stopped before the restore finished. Current data is unchanged.");
    }
}
