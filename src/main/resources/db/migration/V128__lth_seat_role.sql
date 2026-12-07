-- Local Transformation Head is one seat role on the Center's configured position.
-- The product role name is longer than the original organization role column.
ALTER TABLE org_position DROP CONSTRAINT IF EXISTS timesheet_position_role_type_check;
ALTER TABLE org_position ALTER COLUMN role_type TYPE VARCHAR(40);
ALTER TABLE org_seat ALTER COLUMN role_type TYPE VARCHAR(40);
