CREATE INDEX ix_audit_event_occurred_at
    ON audit_event (occurred_at DESC, id DESC);
