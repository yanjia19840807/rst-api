-- A TMS session belongs to a seat. Sessions opened without a delegation stored
-- a null position_id. Fill that seat when the agent currently has exactly one
-- AGENT seat in the source this center uses. Leave the row alone when the seat
-- is missing, ambiguous, or already has another RUNNING session.
-- Vacant seats keep a null agent_ccgid. audit_event is not changed.
-- Drop the per-agent running index only after every RUNNING row has a seat.

WITH agent_seat AS (
    SELECT upper(person.ccgid) AS ccgid,
           min(seat.position_id) AS position_id
    FROM org_person person
    JOIN source_snapshot snap
      ON snap.id = person.source_snapshot_id
     AND snap.status = 'ACTIVE'
    LEFT JOIN center_source source_mode
      ON source_mode.center = person.center
    JOIN org_seat seat
      ON seat.source_snapshot_id = person.source_snapshot_id
     AND upper(seat.ccgid) = upper(person.ccgid)
     AND seat.role_type = 'AGENT'
    WHERE (
            coalesce(source_mode.source_mode, 'TIMESHEET') = 'MYHR_SKPI'
        AND snap.kind = 'MYHR'
          )
       OR (
            coalesce(source_mode.source_mode, 'TIMESHEET') <> 'MYHR_SKPI'
        AND snap.kind = 'DAILY'
          )
    GROUP BY upper(person.ccgid)
    HAVING count(DISTINCT seat.position_id) = 1
)
UPDATE tms_session session
SET position_id = agent_seat.position_id
FROM agent_seat
WHERE session.position_id IS NULL
  AND session.agent_ccgid IS NOT NULL
  AND upper(session.agent_ccgid) = agent_seat.ccgid
  AND NOT (
        session.status = 'RUNNING'
    AND EXISTS (
            SELECT 1
            FROM tms_session other
            WHERE other.id <> session.id
              AND other.status = 'RUNNING'
              AND other.position_id = agent_seat.position_id
        )
  );

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM tms_session
        WHERE status = 'RUNNING'
          AND position_id IS NULL
    ) THEN
        DROP INDEX IF EXISTS uk_tms_session_one_running_per_agent;
    END IF;
END $$;
