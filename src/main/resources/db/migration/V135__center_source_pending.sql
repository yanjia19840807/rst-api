-- A center keeps reading its current source until both kinds of the pending source sync.

ALTER TABLE center_source
    ADD COLUMN pending_source_mode VARCHAR(16),
    ADD COLUMN pending_org_ready BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN pending_kpi_ready BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE center_source
    ADD CONSTRAINT center_source_pending_mode_check
        CHECK (pending_source_mode IS NULL OR pending_source_mode IN ('TIMESHEET', 'MYHR_SKPI'));

ALTER TABLE center_source
    ADD CONSTRAINT center_source_pending_differs
        CHECK (pending_source_mode IS NULL OR pending_source_mode <> source_mode);
