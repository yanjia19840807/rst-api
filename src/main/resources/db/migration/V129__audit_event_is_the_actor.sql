ALTER TABLE task_actor
    ADD COLUMN latest_audit_event_id UUID;

-- Completed review steps kept the person on the actor. Move that snapshot
-- into audit_event and point the step at it. The event id is the actor id,
-- which is already unique and is not used as an audit id.
INSERT INTO audit_event (
    id, entity_type, entity_id, action,
    subject_ccgid, subject_name, actor_ccgid, actor_name,
    subject_position_id, occurred_at)
SELECT
    ta.id,
    'EXERCISE',
    pi.exercise_id,
    CASE WHEN ta.status = 'RETURNED' THEN 'RETURN' ELSE 'APPROVE' END,
    COALESCE(NULLIF(btrim(ta.ccgid), ''), 'SYSTEM'),
    NULLIF(btrim(ta.subject_name), ''),
    COALESCE(NULLIF(btrim(ta.acted_by_ccgid), ''), NULLIF(btrim(ta.ccgid), ''), 'SYSTEM'),
    COALESCE(NULLIF(btrim(ta.acted_by_name), ''), NULLIF(btrim(ta.subject_name), '')),
    NULLIF(btrim(ta.position_id), ''),
    COALESCE(ta.acted_at, pt.completed_at, pi.submitted_at, now())
FROM task_actor ta
JOIN process_task pt ON pt.id = ta.task_id
JOIN process_instance pi ON pi.id = pt.instance_id
WHERE ta.status IN ('APPROVED', 'RETURNED')
  AND ta.actor_type <> 'INITIATOR'
  AND pt.node_code <> 'SUBMIT'
  AND NOT EXISTS (SELECT 1 FROM audit_event e WHERE e.id = ta.id);

UPDATE task_actor ta
SET latest_audit_event_id = ta.id
FROM process_task pt
WHERE pt.id = ta.task_id
  AND ta.status IN ('APPROVED', 'RETURNED')
  AND ta.actor_type <> 'INITIATOR'
  AND pt.node_code <> 'SUBMIT'
  AND EXISTS (SELECT 1 FROM audit_event e WHERE e.id = ta.id);

-- A submit step uses the SUBMIT event already written for the exercise.
UPDATE task_actor ta
SET latest_audit_event_id = (
    SELECT e.id
    FROM process_task pt
    JOIN process_instance pi ON pi.id = pt.instance_id
    JOIN audit_event e
      ON e.entity_type = 'EXERCISE'
     AND e.entity_id = pi.exercise_id
     AND e.action = 'SUBMIT'
     AND e.occurred_at <= COALESCE(ta.acted_at, pt.completed_at, pi.submitted_at) + interval '5 seconds'
    WHERE pt.id = ta.task_id
    ORDER BY e.occurred_at DESC
    LIMIT 1)
WHERE ta.actor_type = 'INITIATOR'
  AND ta.latest_audit_event_id IS NULL
  AND EXISTS (
      SELECT 1 FROM process_task pt
      WHERE pt.id = ta.task_id AND pt.node_code = 'SUBMIT');

-- Submits that never received an audit event keep the copied submitter.
INSERT INTO audit_event (
    id, entity_type, entity_id, action,
    subject_ccgid, subject_name, actor_ccgid, actor_name,
    subject_position_id, occurred_at)
SELECT
    ta.id,
    'EXERCISE',
    pi.exercise_id,
    'SUBMIT',
    COALESCE(NULLIF(btrim(pi.submitted_by_ccgid), ''), 'SYSTEM'),
    NULLIF(btrim(pi.submitted_by_name), ''),
    COALESCE(
        NULLIF(btrim(pi.submitted_by_actor_ccgid), ''),
        NULLIF(btrim(pi.submitted_by_ccgid), ''),
        'SYSTEM'),
    COALESCE(NULLIF(btrim(pi.submitted_by_actor_name), ''), NULLIF(btrim(pi.submitted_by_name), '')),
    NULL,
    COALESCE(ta.acted_at, pi.submitted_at, now())
FROM task_actor ta
JOIN process_task pt ON pt.id = ta.task_id
JOIN process_instance pi ON pi.id = pt.instance_id
WHERE ta.actor_type = 'INITIATOR'
  AND pt.node_code = 'SUBMIT'
  AND ta.latest_audit_event_id IS NULL
  AND NOT EXISTS (SELECT 1 FROM audit_event e WHERE e.id = ta.id);

UPDATE task_actor ta
SET latest_audit_event_id = ta.id
FROM process_task pt
WHERE pt.id = ta.task_id
  AND ta.actor_type = 'INITIATOR'
  AND pt.node_code = 'SUBMIT'
  AND ta.latest_audit_event_id IS NULL
  AND EXISTS (SELECT 1 FROM audit_event e WHERE e.id = ta.id);

ALTER TABLE task_actor
    DROP COLUMN subject_name,
    DROP COLUMN acted_by_ccgid,
    DROP COLUMN acted_by_name;

ALTER TABLE process_instance
    DROP COLUMN submitted_by_name,
    DROP COLUMN submitted_by_actor_ccgid,
    DROP COLUMN submitted_by_actor_name;
