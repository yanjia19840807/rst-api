-- Position Center lives on org_position again. Daily rows take the snapshot
-- Center. MyHR snapshots are global (center ''). Occupied MyHR seats inherit
-- the occupant Center, and vacant parents inherit a child seat's Center.
-- Position Report Country fills the rest on the next import.

ALTER TABLE org_position
    ADD COLUMN center VARCHAR(120) NOT NULL DEFAULT '';

UPDATE org_position p
SET center = r.center
FROM source_snapshot r
WHERE r.id = p.source_snapshot_id
  AND r.kind = 'DAILY'
  AND r.center IS NOT NULL
  AND r.center <> ''
  AND (p.center IS NULL OR p.center = '');

UPDATE org_position p
SET center = src.center
FROM (
    SELECT DISTINCT ON (s.source_snapshot_id, s.position_id)
        s.source_snapshot_id,
        s.position_id,
        pe.center
    FROM org_seat s
    JOIN org_person pe
      ON pe.source_snapshot_id = s.source_snapshot_id
     AND pe.ccgid = s.ccgid
    JOIN source_snapshot r
      ON r.id = s.source_snapshot_id
    WHERE r.kind = 'MYHR'
      AND pe.center IS NOT NULL
      AND pe.center <> ''
    ORDER BY s.source_snapshot_id, s.position_id, s.ccgid
) src
WHERE p.source_snapshot_id = src.source_snapshot_id
  AND p.position_id = src.position_id
  AND (p.center IS NULL OR p.center = '');

UPDATE org_position p
SET center = src.center
FROM (
    SELECT DISTINCT ON (e.source_snapshot_id, e.parent_position_id)
        e.source_snapshot_id,
        e.parent_position_id AS position_id,
        child.center
    FROM org_position_parent e
    JOIN org_position child
      ON child.source_snapshot_id = e.source_snapshot_id
     AND child.position_id = e.position_id
    JOIN source_snapshot r
      ON r.id = e.source_snapshot_id
    WHERE r.kind = 'MYHR'
      AND child.center IS NOT NULL
      AND child.center <> ''
    ORDER BY e.source_snapshot_id, e.parent_position_id, child.position_id
) src
WHERE p.source_snapshot_id = src.source_snapshot_id
  AND p.position_id = src.position_id
  AND (p.center IS NULL OR p.center = '');
