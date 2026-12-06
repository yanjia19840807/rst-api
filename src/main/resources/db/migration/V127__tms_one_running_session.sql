-- One person may keep several PAUSED sessions, and only one RUNNING session.
-- Occupied seats are keyed by agent_ccgid. Vacant seats store a null agent_ccgid,
-- so the seat is keyed by position_id. PostgreSQL unique indexes do not treat
-- nulls as duplicates, which is why each index excludes null keys.

CREATE UNIQUE INDEX uk_tms_session_one_running_per_agent
    ON tms_session (agent_ccgid)
    WHERE status = 'RUNNING' AND agent_ccgid IS NOT NULL;

CREATE UNIQUE INDEX uk_tms_session_one_running_per_position
    ON tms_session (position_id)
    WHERE status = 'RUNNING' AND position_id IS NOT NULL;
