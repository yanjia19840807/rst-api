-- Domain Head person and position taken from the Daily file.
-- Center Role seats are merged with these rows; the rows themselves are
-- replaced only when a new Daily snapshot is activated.

CREATE TABLE IF NOT EXISTS org_reported_domain_head (
    source_snapshot_id UUID NOT NULL REFERENCES source_snapshot(id) ON DELETE CASCADE,
    ccgid VARCHAR(32) NOT NULL,
    position_id VARCHAR(80) NOT NULL,
    PRIMARY KEY (source_snapshot_id, ccgid, position_id)
);
