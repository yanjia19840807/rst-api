-- A hierarchy may hold several Toolkits so countries can be sized separately.
-- One active Shared KPI line belongs to only one undeleted Toolkit on that
-- hierarchy. A disabled Toolkit still holds its lines. Deleting the Toolkit
-- or the line releases the line.

DROP INDEX IF EXISTS uk_toolkit_hierarchy_active;

CREATE OR REPLACE FUNCTION reject_shared_kpi_already_assigned()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    owner_deleted boolean;
BEGIN
    IF NEW.is_deleted THEN
        RETURN NEW;
    END IF;

    SELECT toolkit.is_deleted
      INTO owner_deleted
      FROM toolkit
     WHERE toolkit.id = NEW.toolkit_id;

    IF owner_deleted IS NULL OR owner_deleted THEN
        RETURN NEW;
    END IF;

    IF EXISTS (
        SELECT 1
          FROM toolkit_shared_kpi_selection selection
          JOIN toolkit other ON other.id = selection.toolkit_id
          JOIN toolkit owner ON owner.id = NEW.toolkit_id
         WHERE selection.is_deleted = FALSE
           AND other.is_deleted = FALSE
           AND selection.toolkit_id <> NEW.toolkit_id
           AND other.supervisor_position_id = owner.supervisor_position_id
           AND other.center = owner.center
           AND other.domain = owner.domain
           AND other.pl1 = owner.pl1
           AND other.pl2 = owner.pl2
           AND other.primary_pl3_code = owner.primary_pl3_code
           AND selection.carrier = NEW.carrier
           AND selection.site = NEW.site
           AND selection.customer_country = NEW.customer_country
    ) THEN
        RAISE EXCEPTION 'shared-kpi-already-assigned'
            USING ERRCODE = '23505';
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_shared_kpi_already_assigned ON toolkit_shared_kpi_selection;

CREATE TRIGGER trg_shared_kpi_already_assigned
    BEFORE INSERT OR UPDATE ON toolkit_shared_kpi_selection
    FOR EACH ROW
    EXECUTE FUNCTION reject_shared_kpi_already_assigned();
