package com.cmacgm.gbs.rst.api.admin.database;

/**
 * What one backup file holds.
 */
public enum BackupKind {
    /** Rows only. The target already has the tables of the same database version. */
    DATA,
    /** Tables and rows. {@code psql} can load it into an empty database. */
    SCHEMA_DATA
}
