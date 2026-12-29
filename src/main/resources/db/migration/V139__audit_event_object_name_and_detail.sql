-- object_name keeps the name at the time of the action. detail keeps what changed.
-- Rows written before this version keep both empty.
ALTER TABLE audit_event
    ADD COLUMN object_name VARCHAR(400);

ALTER TABLE audit_event
    ADD COLUMN detail JSONB;
