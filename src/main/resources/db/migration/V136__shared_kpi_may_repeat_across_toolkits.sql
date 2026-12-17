-- A hierarchy may hold several Toolkits for separate products that share the
-- same Carrier / Site / Customer Country. Each Toolkit keeps its own Volume,
-- cycle time, team and sizing. The same Toolkit still cannot hold two active
-- rows of one line (uk_toolkit_shared_kpi_active).

DROP TRIGGER IF EXISTS trg_shared_kpi_already_assigned ON toolkit_shared_kpi_selection;
DROP FUNCTION IF EXISTS reject_shared_kpi_already_assigned();
