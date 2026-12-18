-- V97 dropped process_task_node_code_check, which did not exist yet.
-- V59's process_task_node_check remained and still allows only
-- SUBMIT / MANAGER / CDH / LTH. Every submit inserts SR_MANAGER and is rolled back.

ALTER TABLE process_task DROP CONSTRAINT IF EXISTS process_task_node_check;
