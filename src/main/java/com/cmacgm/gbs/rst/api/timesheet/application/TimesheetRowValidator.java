package com.cmacgm.gbs.rst.api.timesheet.application;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReportParser.ReportRow;
import com.cmacgm.gbs.rst.api.timesheet.domain.TimesheetSyncErrorCode;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceIssue;

/**
 * Shared row checks for Daily / Monthly.
 *
 * <p>Monthly checks RST-applicable Production + Productive rows only:
 * required cells and typed {@code hc}. Date and Center come from the file name.
 *
 * <p>Daily person fields are checked on every row before people are
 * collected. Supervisor / Sr Manager fields are checked only on
 * RST-applicable Production + Productive rows; those rows and every other
 * complete row still build positions. Daily date and Center come from the
 * file name. Daily never validates {@code hc}.
 *
 * <p>A missing required column, an unreadable file, a missing file date, or
 * an empty result fails the run. A problem on one row is recorded and that
 * row is left out. Daily does not treat one person on two seats as a conflict.
 */
final class TimesheetRowValidator {

    private static final Set<String> FORMAL_CODES = Set.of(
            TimesheetSyncErrorCode.INVALID_HEADER.code(),
            TimesheetSyncErrorCode.EMPTY_FILE.code(),
            TimesheetSyncErrorCode.INVALID_DATE.code(),
            TimesheetSyncErrorCode.INVALID_MONTH.code(),
            TimesheetSyncErrorCode.SOURCE_UNAVAILABLE.code(),
            TimesheetSyncErrorCode.CUTOVER_CONFLICT.code(),
            TimesheetSyncErrorCode.COUNT_MISMATCH.code(),
            TimesheetSyncErrorCode.PERIOD_MISMATCH.code(),
            TimesheetSyncErrorCode.DATE_MISMATCH.code(),
            TimesheetSyncErrorCode.AMBIGUOUS_SOURCE.code());

    private TimesheetRowValidator() {
    }

    static List<SourceIssue> validate(
            UUID runId, String kind, LocalDate expectedDate, List<ReportRow> rows, java.time.Instant now) {
        return validate(runId, kind, expectedDate, rows, now, GbsProcessCatalog.allowing());
    }

    /**
     * Validates RST-in-scope rows. Out-of-scope rows are skipped.
     *
     * @param runId sync run
     * @param kind DAILY or MONTHLY
     * @param expectedDate file-name date
     * @param rows parsed rows
     * @param now issue timestamp
     * @param catalog RST-applicable PL3 codes
     * @return issues
     */
    static List<SourceIssue> validate(
            UUID runId,
            String kind,
            LocalDate expectedDate,
            List<ReportRow> rows,
            java.time.Instant now,
            GbsProcessCatalog catalog) {
        GbsProcessCatalog processes = catalog == null ? GbsProcessCatalog.allowing() : catalog;
        List<SourceIssue> issues = new ArrayList<>();
        for (ReportRow row : rows) {
            if ("DAILY".equals(kind)) {
                issues.addAll(validateDailyPeople(runId, List.of(row), now));
                issues.addAll(validateDailyPositions(runId, List.of(row), now, processes));
                continue;
            }
            if (!inScope(kind, row, processes)) {
                continue;
            }
            require(issues, runId, now, row, "emp_emp_id", hasText(row.empId()));
            require(issues, runId, now, row, "emp_ccgid", hasText(row.empCcgid()));
            require(issues, runId, now, row, "supervisor_position_id", hasText(row.supervisorPositionId()));
            require(issues, runId, now, row, "pl3_code", hasText(row.pl3Code()));
            require(issues, runId, now, row, "pl3", hasText(row.pl3Name()));
            require(issues, runId, now, row, "gbs_domain", hasText(row.domain()));
            require(issues, runId, now, row, "pl1", hasText(row.pl1()));
            require(issues, runId, now, row, "pl2", hasText(row.pl2()));
            require(issues, runId, now, row, "carrier", hasText(row.carrier()));
            require(issues, runId, now, row, "site", hasText(row.site()));
            require(issues, runId, now, row, "customer_country", hasText(row.customerCountry()));
            requireHc(issues, runId, now, row);
        }
        return issues;
    }

    /**
     * Required person cells on every Daily row. Date and Center come from
     * the file name.
     *
     * @param runId sync run
     * @param rows parsed rows
     * @param now issue timestamp
     * @return person-field issues
     */
    static List<SourceIssue> validateDailyPeople(UUID runId, List<ReportRow> rows, java.time.Instant now) {
        List<SourceIssue> issues = new ArrayList<>();
        for (ReportRow row : rows) {
            requireDailyPerson(issues, runId, now, row);
        }
        return issues;
    }

    /**
     * Required hierarchy cells on Daily position rows. Date and Center
     * come from the file name.
     *
     * @param runId sync run
     * @param rows parsed rows
     * @param now issue timestamp
     * @param catalog RST-applicable PL3 codes
     * @return position-field issues
     */
    static List<SourceIssue> validateDailyPositions(
            UUID runId, List<ReportRow> rows, java.time.Instant now, GbsProcessCatalog catalog) {
        List<SourceIssue> issues = new ArrayList<>();
        for (ReportRow row : rows) {
            if (!inScope("DAILY", row, catalog)) {
                continue;
            }
            requireDailyHierarchy(issues, runId, now, row);
        }
        return issues;
    }

    /**
     * Whether this row is checked for Daily hierarchy fields, or kept for
     * Monthly scope and Delivery HC. Both require an RST-applicable
     * Production + Productive line. Daily org rows are built either way.
     * Daily person fields are checked even when this is false.
     *
     * @param kind DAILY or MONTHLY
     * @param row parsed row
     * @param catalog RST-applicable PL3 codes
     * @return true when the row is kept for RST validation
     */
    static boolean inScope(String kind, ReportRow row, GbsProcessCatalog catalog) {
        GbsProcessCatalog processes = catalog == null ? GbsProcessCatalog.allowing() : catalog;
        if (!"DAILY".equals(kind) && !"MONTHLY".equals(kind)) {
            return false;
        }
        if (!processes.applies(row.pl3Code())) {
            return false;
        }
        return isProductionLine(row);
    }

    /**
     * Daily hierarchy checks and Monthly scope use Production + Productive rows.
     *
     * @param row parsed row
     * @return true when the row is Production and Productive
     */
    static boolean isProductionLine(ReportRow row) {
        return "production".equalsIgnoreCase(nullToEmpty(row.managementOrProduction()))
                && "productive".equalsIgnoreCase(nullToEmpty(row.costType()));
    }

    /**
     * Whether the employee identity on a Daily row can be persisted.
     * A row that fails this check is skipped and recorded.
     *
     * @param row parsed row
     * @return true when employee id, CCGID, name, and position are present
     */
    static boolean isCompleteDaily(ReportRow row) {
        return hasText(row.empId())
                && hasText(row.empCcgid())
                && hasText(row.empName())
                && hasText(row.empPositionId());
    }

    private static void requireDailyPerson(
            List<SourceIssue> issues, UUID runId, java.time.Instant now, ReportRow row) {
        require(issues, runId, now, row, "emp_emp_id", hasText(row.empId()));
        require(issues, runId, now, row, "emp_ccgid", hasText(row.empCcgid()));
        require(issues, runId, now, row, "emp_name", hasText(row.empName()));
        require(issues, runId, now, row, "emp_position_id", hasText(row.empPositionId()));
    }

    private static void requireDailyHierarchy(
            List<SourceIssue> issues, UUID runId, java.time.Instant now, ReportRow row) {
        require(issues, runId, now, row, "supervisor_emp_id", hasText(row.supervisorId()));
        require(issues, runId, now, row, "supervisor_ccgid", hasText(row.supervisorCcgid()));
        require(issues, runId, now, row, "supervisor_name", hasText(row.supervisorName()));
        require(issues, runId, now, row, "supervisor_position_id", hasText(row.supervisorPositionId()));
        require(issues, runId, now, row, "sr_manager_emp_id", hasText(row.srManagerId()));
        require(issues, runId, now, row, "sr_manager_ccgid", hasText(row.srManagerCcgid()));
        require(issues, runId, now, row, "sr_manager_name", hasText(row.srManagerName()));
        require(issues, runId, now, row, "sr_manager_position_id", hasText(row.srManagerPositionId()));
    }

    /**
     * Whether a Monthly row has every required cell. Date and Center come
     * from the file name. This check ignores management and cost type;
     * callers keep only Production + Productive rows.
     *
     * @param row parsed row
     * @return true when the row can be persisted
     */
    static boolean isCompleteMonthly(ReportRow row) {
        return hasText(row.empId())
                && hasText(row.empCcgid())
                && hasText(row.supervisorPositionId())
                && hasText(row.pl3Code())
                && hasText(row.pl3Name())
                && hasText(row.domain())
                && hasText(row.pl1())
                && hasText(row.pl2())
                && hasText(row.carrier())
                && hasText(row.site())
                && hasText(row.customerCountry())
                && hasUsableHc(row);
    }

    /**
     * Whether this issue should be stored without failing the run.
     * File format and an empty result fail the run. A single row does not.
     *
     * @param issue persisted or computed issue
     * @return true when the code does not fail the run
     */
    static boolean isAdvisory(SourceIssue issue) {
        return isAdvisory(issue, "DAILY");
    }

    /**
     * Whether this issue should be stored without failing the run.
     *
     * @param issue persisted or computed issue
     * @param kind DAILY or MONTHLY; row issues are advisory for both
     * @return true when the code does not fail the run
     */
    static boolean isAdvisory(SourceIssue issue, String kind) {
        return issue != null && !FORMAL_CODES.contains(issue.getCode());
    }

    static LocalDate rowDate(ReportRow row) {
        if (row.date() != null) {
            return row.date();
        }
        if (row.month() != null) {
            return row.month().withDayOfMonth(row.month().lengthOfMonth());
        }
        return null;
    }

    private static void requireHc(
            List<SourceIssue> issues, UUID runId, java.time.Instant now, ReportRow row) {
        if (row.hc() != null && row.hc().invalid()) {
            issues.add(SourceIssue.error(
                    runId,
                    TimesheetSyncErrorCode.INVALID_HC,
                    "hc is not a valid number.",
                    row.empId(),
                    row.empCcgid(),
                    row.empPositionId(),
                    row.pl3Code(),
                    row.sourceRow(),
                    now));
            return;
        }
        require(issues, runId, now, row, "hc", hasUsableHc(row));
    }

    private static boolean hasUsableHc(ReportRow row) {
        return row.hc() != null && !row.hc().invalid() && row.hc().value() != null;
    }

    private static void require(
            List<SourceIssue> issues,
            UUID runId,
            java.time.Instant now,
            ReportRow row,
            String field,
            boolean ok) {
        if (ok) {
            return;
        }
        issues.add(SourceIssue.error(
                runId,
                TimesheetSyncErrorCode.MISSING_FIELD,
                "Missing " + field + ".",
                row.empId(),
                row.empCcgid(),
                row.empPositionId(),
                row.pl3Code(),
                row.sourceRow(),
                now));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
