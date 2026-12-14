-- Production Support Excel import records a batch with import_type SUPPORT.
-- The original check only allowed volume and holiday imports, so a valid
-- support workbook rolled back with a data-conflict.
ALTER TABLE data_import_batch DROP CONSTRAINT IF EXISTS data_import_batch_import_type_check;
ALTER TABLE data_import_batch
    ADD CONSTRAINT data_import_batch_import_type_check
    CHECK (import_type IN ('MONTHLY_VOLUME', 'DAILY_VOLUME', 'SLOT_VOLUME', 'HOLIDAY', 'SUPPORT'));
