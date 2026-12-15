package com.cmacgm.gbs.rst.api.timesheet.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReportParser.HcValue;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReportParser.ReportRow;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPositionParent;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceIssue;
import org.junit.jupiter.api.Test;

class TimesheetDailyCalculatorTests {

    private static final GbsProcessCatalog RST_YES = GbsProcessCatalog.allowing("PL3");

    private final TimesheetDailyCalculator calculator = new TimesheetDailyCalculator();

    @Test
    void personComesFromDistinctEmpColumns() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).isEmpty();
        assertThat(result.people())
                .extracting(OrgPerson::getCcgid, OrgPerson::getCenter, OrgPerson::getEmail)
                .contains(org.assertj.core.groups.Tuple.tuple("S00000001", "GBS INDIA", "s00000001@dev.local"));
        assertThat(result.people())
                .extracting(OrgPerson::getCcgid)
                .contains("S00000002", "S00000003", "S00000004");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("EMP-POS-1", "AGENT"),
                        org.assertj.core.groups.Tuple.tuple("POS-SUP-1", "SUPERVISOR"),
                        org.assertj.core.groups.Tuple.tuple("POS-SRM-1", "SR_MANAGER"),
                        org.assertj.core.groups.Tuple.tuple("POS-DH-1", "DOMAIN_HEAD"));
        assertThat(result.seats())
                .extracting(
                        OrgSeat::getCcgid,
                        OrgSeat::getPositionId,
                        OrgSeat::getRoleType)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("S00000001", "EMP-POS-1", "AGENT"),
                        org.assertj.core.groups.Tuple.tuple("S00000002", "POS-SUP-1", "SUPERVISOR"),
                        org.assertj.core.groups.Tuple.tuple("S00000003", "POS-SRM-1", "SR_MANAGER"),
                        org.assertj.core.groups.Tuple.tuple("S00000004", "POS-DH-1", "DOMAIN_HEAD"));
        assertThat(parentIds(result, "POS-SRM-1", "SR_MANAGER")).containsExactly("POS-DH-1");
    }

    @Test
    void persistsEmpJobRoleOnThePerson() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row(
                        "S00000001",
                        "EMP-1",
                        "Agent One",
                        "EMP-POS-1",
                        "production",
                        "productive",
                        "SRM-1",
                        "GBS INDIA",
                        "POS-SUP-1",
                        "Billing Clerk")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).isEmpty();
        assertThat(result.people())
                .filteredOn(person -> "S00000001".equals(person.getCcgid()))
                .extracting(OrgPerson::getJobRole)
                .containsExactly("Billing Clerk");
        assertThat(result.people())
                .filteredOn(person -> !"S00000001".equals(person.getCcgid()))
                .extracting(OrgPerson::getJobRole)
                .containsOnly((String) null);
    }

    @Test
    void buildsPositionsWhenPl3IsNotRstApplicable() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row("S00000002", "SUP-1", "Supervisor One", "POS-SUP-1", "production", "productive")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                GbsProcessCatalog.allowing("OTHER"));

        assertThat(result.people())
                .extracting(OrgPerson::getCcgid)
                .contains("S00000002", "S00000003", "S00000004");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId)
                .contains("POS-SUP-1");
        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId)
                .contains(org.assertj.core.groups.Tuple.tuple("S00000002", "POS-SUP-1"));
        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("EMPTY_FILE");
    }

    @Test
    void buildsPositionsWhenRowIsNotProductionProductive() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "management", "non-productive")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.people())
                .extracting(OrgPerson::getCcgid)
                .contains("S00000001", "S00000002", "S00000003", "S00000004");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("EMP-POS-1", "AGENT"));
        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId, OrgSeat::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("S00000001", "EMP-POS-1", "AGENT"));
        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("MISSING_FIELD");
    }

    @Test
    void doesNotRequireHierarchyWhenPl3IsNotRstApplicable() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row("S00000002", "SUP-1", "Supervisor One", "POS-SUP-1", "production", "productive", "")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                GbsProcessCatalog.allowing("OTHER"));

        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S00000002");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId)
                .contains("POS-SUP-1");
        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("MISSING_FIELD");
    }

    @Test
    void requiresHierarchyOnRstApplicableLines() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive", "")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues())
                .extracting(SourceIssue::getCode, SourceIssue::getMessage)
                .contains(org.assertj.core.groups.Tuple.tuple("MISSING_FIELD", "Missing sr_manager_emp_id."));
        assertThat(result.issues()).allMatch(issue -> TimesheetRowValidator.isAdvisory(issue, "DAILY"));
        assertThat(result.issues())
                .extracting(SourceIssue::getMessage)
                .noneMatch(message -> message.contains("domain_head"));
        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("EMPTY_FILE");
        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S00000001");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId)
                .contains("EMP-POS-1", "POS-SUP-1", "POS-SRM-1");
    }

    @Test
    void ignoresDomainHeadColumnsWhenBuildingPositions() {
        UUID runId = UUID.randomUUID();
        ReportRow withoutDomainHead = new ReportRow(
                2,
                LocalDate.of(2026, 7, 27),
                null,
                "EMP-1",
                "S00000001",
                "Agent One",
                "s00000001@dev.local",
                "EMP-POS-1",
                "SUP-1",
                "S00000002",
                "Supervisor One",
                "POS-SUP-1",
                "SRM-1",
                "S00000003",
                "Manager One",
                "POS-SRM-1",
                "",
                "",
                "",
                "",
                "GBS INDIA",
                "Site",
                "Finance",
                "PL1",
                "PL2",
                "PL3",
                "PL3 Name",
                "CMA",
                "MY",
                new HcValue(BigDecimal.ONE, false),
                "production",
                "productive",
                null);

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(withoutDomainHead), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("MISSING_FIELD");
        assertThat(result.people()).extracting(OrgPerson::getCcgid).doesNotContain("S00000004");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("EMP-POS-1", "AGENT"),
                        org.assertj.core.groups.Tuple.tuple("POS-SUP-1", "SUPERVISOR"),
                        org.assertj.core.groups.Tuple.tuple("POS-SRM-1", "SR_MANAGER"))
                .doesNotContain(org.assertj.core.groups.Tuple.tuple("POS-DH-1", "DOMAIN_HEAD"));
        assertThat(parentIds(result, "POS-SRM-1", "SR_MANAGER")).isEmpty();
    }

    @Test
    void ignoresHcOnDailyRows() {
        UUID runId = UUID.randomUUID();
        ReportRow withInvalidHc = row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive");
        withInvalidHc = new ReportRow(
                withInvalidHc.sourceRow(),
                withInvalidHc.date(),
                withInvalidHc.month(),
                withInvalidHc.empId(),
                withInvalidHc.empCcgid(),
                withInvalidHc.empName(),
                withInvalidHc.empEmail(),
                withInvalidHc.empPositionId(),
                withInvalidHc.supervisorId(),
                withInvalidHc.supervisorCcgid(),
                withInvalidHc.supervisorName(),
                withInvalidHc.supervisorPositionId(),
                withInvalidHc.srManagerId(),
                withInvalidHc.srManagerCcgid(),
                withInvalidHc.srManagerName(),
                withInvalidHc.srManagerPositionId(),
                withInvalidHc.domainHeadId(),
                withInvalidHc.domainHeadCcgid(),
                withInvalidHc.domainHeadName(),
                withInvalidHc.domainHeadPositionId(),
                withInvalidHc.center(),
                withInvalidHc.site(),
                withInvalidHc.domain(),
                withInvalidHc.pl1(),
                withInvalidHc.pl2(),
                withInvalidHc.pl3Code(),
                withInvalidHc.pl3Name(),
                withInvalidHc.carrier(),
                withInvalidHc.customerCountry(),
                new HcValue(null, true),
                withInvalidHc.managementOrProduction(),
                withInvalidHc.costType(),
                withInvalidHc.empJobRole());

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(withInvalidHc), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("INVALID_HC", "MISSING_FIELD");
        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S00000001");
        assertThat(result.positions()).isNotEmpty();
    }

    @Test
    void persistsPositionsWhenHierarchyIsIncomplete() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(
                        row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive"),
                        row("S00000006", "EMP-6", "Agent Six", "EMP-POS-6", "production", "productive", "")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).contains("MISSING_FIELD");
        assertThat(result.issues()).allMatch(issue -> TimesheetRowValidator.isAdvisory(issue, "DAILY"));
        assertThat(result.people())
                .extracting(OrgPerson::getCcgid)
                .contains("S00000001", "S00000006");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId)
                .contains("EMP-POS-1", "EMP-POS-6", "POS-SUP-1", "POS-SRM-1");
    }

    @Test
    void createsEmptySupervisorSeatWhenPersonFieldsAreMissing() {
        UUID runId = UUID.randomUUID();
        ReportRow emptySupervisor = new ReportRow(
                2,
                LocalDate.of(2026, 7, 27),
                null,
                "EMP-1",
                "S00000001",
                "Agent One",
                "s00000001@dev.local",
                "EMP-POS-1",
                "",
                "",
                "",
                "181664",
                "SRM-1",
                "S00000003",
                "Manager One",
                "POS-SRM-1",
                "DH-1",
                "S00000004",
                "Head One",
                "POS-DH-1",
                "GBS INDIA",
                "Site",
                "Finance",
                "PL1",
                "PL2",
                "PL3",
                "PL3 Name",
                "CMA",
                "MY",
                new HcValue(BigDecimal.ONE, false),
                "production",
                "productive",
                null);

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(emptySupervisor), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.issues())
                .extracting(SourceIssue::getMessage)
                .contains(
                        "Missing supervisor_emp_id.",
                        "Missing supervisor_ccgid.",
                        "Missing supervisor_name.");
        assertThat(result.issues()).allMatch(issue -> TimesheetRowValidator.isAdvisory(issue, "DAILY"));
        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S00000001").doesNotContain("");
        assertThat(result.seats())
                .extracting(OrgSeat::getPositionId)
                .doesNotContain("181664");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("181664", "SUPERVISOR"));
        assertThat(parentIds(result, "EMP-POS-1", "AGENT")).containsExactly("181664");
    }

    @Test
    void usesFilenameCenterInsteadOfRowCenter() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row(
                        "S00000001",
                        "EMP-1",
                        "Agent One",
                        "EMP-POS-1",
                        "production",
                        "productive",
                        "SRM-1",
                        "GBS VIETNAM")),
                Instant.parse("2026-08-23T00:00:00Z"),
                LocalDate.of(2026, 7, 27),
                RST_YES,
                "GBS INDIA");

        assertThat(result.issues()).isEmpty();
        assertThat(result.syncDate()).isEqualTo(LocalDate.of(2026, 7, 27));
        assertThat(result.people())
                .filteredOn(person -> "S00000001".equals(person.getCcgid()))
                .extracting(OrgPerson::getCenter)
                .containsExactly("GBS INDIA");
        assertThat(result.positions()).isNotEmpty();
    }

    @Test
    void keepsPositionsWhenPl3IsNotRstApplicable() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row(
                        "S00000001",
                        "EMP-1",
                        "Agent One",
                        "EMP-POS-1",
                        "production",
                        "productive",
                        "SRM-1",
                        "GBS VIETNAM")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                GbsProcessCatalog.allowing("OTHER"));

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("UNKNOWN_CENTER");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId)
                .contains("EMP-POS-1");
    }

    @Test
    void ignoresRowDateAndUsesFilenameDate() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive")),
                Instant.parse("2026-08-23T00:00:00Z"),
                LocalDate.of(2026, 7, 26),
                RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("DATE_MISMATCH");
        assertThat(result.syncDate()).isEqualTo(LocalDate.of(2026, 7, 26));
        assertThat(result.people()).isNotEmpty();
        assertThat(result.positions()).isNotEmpty();
    }

    @Test
    void samePersonOnTwoEmpPositionsKeepsBothSeats() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(
                        row("S00000001", "EMP-1", "Same Person", "EMP-POS-1", "production", "productive"),
                        row("S00000001", "EMP-1", "Same Person", "EMP-POS-2", "production", "productive")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("PERSON_POSITION_CONFLICT");
        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S00000001");
        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("S00000001", "EMP-POS-1"),
                        org.assertj.core.groups.Tuple.tuple("S00000001", "EMP-POS-2"));
    }

    @Test
    void keepsDualHatRolesOnTheSamePosition() {
        UUID runId = UUID.randomUUID();
        ReportRow asSupervisor = new ReportRow(
                2,
                LocalDate.of(2026, 7, 27),
                null,
                "EMP-1",
                "S00000001",
                "Agent One",
                "s00000001@dev.local",
                "EMP-POS-1",
                "SUP-DONNA",
                "S00000002",
                "Donna",
                "174050",
                "SRM-1",
                "S00000003",
                "Manager One",
                "173171",
                "",
                "",
                "",
                "",
                "GBS INDIA",
                "Site",
                "Finance",
                "PL1",
                "PL2",
                "PL3",
                "PL3 Name",
                "CMA",
                "MY",
                new HcValue(BigDecimal.ONE, false),
                "production",
                "productive",
                null);
        ReportRow asSrManager = new ReportRow(
                3,
                LocalDate.of(2026, 7, 27),
                null,
                "EMP-2",
                "S00000010",
                "Agent Two",
                "s00000010@dev.local",
                "EMP-POS-2",
                "SUP-2",
                "S00000007",
                "Supervisor Two",
                "POS-SUP-2",
                "SRM-DONNA",
                "S00000002",
                "Donna",
                "174050",
                "",
                "",
                "",
                "",
                "GBS INDIA",
                "Site",
                "Finance",
                "PL1",
                "PL2",
                "PL3",
                "PL3 Name",
                "CMA",
                "MY",
                new HcValue(BigDecimal.ONE, false),
                "production",
                "productive",
                null);

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(asSupervisor, asSrManager),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("PERSON_POSITION_CONFLICT");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("174050", "SUPERVISOR"),
                        org.assertj.core.groups.Tuple.tuple("174050", "SR_MANAGER"));
        assertThat(result.seats())
                .extracting(
                        OrgSeat::getCcgid,
                        OrgSeat::getPositionId,
                        OrgSeat::getRoleType)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("S00000002", "174050", "SUPERVISOR"),
                        org.assertj.core.groups.Tuple.tuple("S00000002", "174050", "SR_MANAGER"));
    }

    @Test
    void allowsTwoPeopleOnTheSamePosition() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(
                        row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive"),
                        row("S00000005", "EMP-5", "Agent Five", "EMP-POS-1", "production", "productive")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("OCCUPANCY_CONFLICT");
        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S00000001", "S00000005");
        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("S00000001", "EMP-POS-1"),
                        org.assertj.core.groups.Tuple.tuple("S00000005", "EMP-POS-1"));
    }

    @Test
    void keepsSeatWhenRowIsNotProductionProductive() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(
                        row("S00000001", "EMP-1", "Same Person", "EMP-POS-1", "production", "productive"),
                        row("S00000001", "EMP-1", "Same Person", "EMP-POS-2", "management", "non-productive")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("PERSON_POSITION_CONFLICT");
        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S00000001");
        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("S00000001", "EMP-POS-1"),
                        org.assertj.core.groups.Tuple.tuple("S00000001", "EMP-POS-2"));
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId)
                .contains("EMP-POS-1", "EMP-POS-2");
    }

    @Test
    void keepsEveryParentEdgeWhenANodeHasTwoParents() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(
                        productionRow("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "POS-SUP-1"),
                        dualParentRow("S00000005", "EMP-5", "Agent Five", "EMP-POS-1", "POS-SUP-2")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("HIERARCHY_CONFLICT");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId)
                .contains("EMP-POS-1", "POS-SUP-1", "POS-SUP-2");
        assertThat(parentIds(result, "EMP-POS-1", "AGENT")).containsExactlyInAnyOrder("POS-SUP-1", "POS-SUP-2");
    }

    @Test
    void ignoresHierarchyConflictOnNonProductionRows() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(
                        productionRow("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "POS-SUP-1"),
                        managementRow("S00000005", "EMP-5", "Agent Five", "EMP-POS-1", "POS-SUP-2")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("HIERARCHY_CONFLICT");
        assertThat(parentIds(result, "EMP-POS-1", "AGENT")).containsExactlyInAnyOrder("POS-SUP-1", "POS-SUP-2");
    }

    @Test
    void samePersonOnTwoCentersIsNotAConflict() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(
                        row(
                                "S00000001",
                                "EMP-1",
                                "Same Person",
                                "EMP-POS-1",
                                "production",
                                "productive",
                                "SRM-1",
                                "GBS CHINA"),
                        row(
                                "S00000001",
                                "EMP-1",
                                "Same Person",
                                "EMP-POS-1",
                                "production",
                                "productive",
                                "SRM-1",
                                "GBS INDIA")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.issues()).isEmpty();
        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S00000001");
    }

    @Test
    void collectsHierarchyPeopleAndPositionsFromNonProductionRows() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "management", "non-productive")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.people())
                .extracting(OrgPerson::getCcgid)
                .contains("S00000001", "S00000002", "S00000003", "S00000004");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("EMP-POS-1", "AGENT"));
        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId, OrgSeat::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("S00000001", "EMP-POS-1", "AGENT"));
        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("MISSING_FIELD");
    }

    @Test
    void requiresPersonFieldsOnNonProductionRows() {
        UUID runId = UUID.randomUUID();
        ReportRow missingEmp = row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "management", "non-productive");
        missingEmp = new ReportRow(
                missingEmp.sourceRow(),
                missingEmp.date(),
                missingEmp.month(),
                missingEmp.empId(),
                "",
                missingEmp.empName(),
                missingEmp.empEmail(),
                missingEmp.empPositionId(),
                missingEmp.supervisorId(),
                missingEmp.supervisorCcgid(),
                missingEmp.supervisorName(),
                missingEmp.supervisorPositionId(),
                missingEmp.srManagerId(),
                missingEmp.srManagerCcgid(),
                missingEmp.srManagerName(),
                missingEmp.srManagerPositionId(),
                missingEmp.domainHeadId(),
                missingEmp.domainHeadCcgid(),
                missingEmp.domainHeadName(),
                missingEmp.domainHeadPositionId(),
                missingEmp.center(),
                missingEmp.site(),
                missingEmp.domain(),
                missingEmp.pl1(),
                missingEmp.pl2(),
                missingEmp.pl3Code(),
                missingEmp.pl3Name(),
                missingEmp.carrier(),
                missingEmp.customerCountry(),
                missingEmp.hc(),
                missingEmp.managementOrProduction(),
                missingEmp.costType(),
                missingEmp.empJobRole());

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(missingEmp), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.issues())
                .extracting(SourceIssue::getCode, SourceIssue::getMessage)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("MISSING_FIELD", "Missing emp_ccgid."),
                        org.assertj.core.groups.Tuple.tuple("EMPTY_FILE", "No rows remained after filtering."));
        assertThat(result.issues())
                .filteredOn(issue -> "MISSING_FIELD".equals(issue.getCode()))
                .allMatch(issue -> TimesheetRowValidator.isAdvisory(issue, "DAILY"));
        assertThat(result.issues())
                .filteredOn(issue -> "EMPTY_FILE".equals(issue.getCode()))
                .allMatch(issue -> !TimesheetRowValidator.isAdvisory(issue, "DAILY"));
        assertThat(result.issues())
                .extracting(SourceIssue::getMessage)
                .noneMatch(message -> message.contains("supervisor") || message.contains("sr_manager"));
        assertThat(result.people()).isEmpty();
        assertThat(result.positions()).isEmpty();
    }

    @Test
    void skipsIncompleteEmployeeRowAndKeepsTheRest() {
        UUID runId = UUID.randomUUID();
        ReportRow missingEmp = row("S00000999", "EMP-9", "Dropped Agent", "EMP-POS-9", "production", "productive");
        missingEmp = new ReportRow(
                3,
                missingEmp.date(),
                missingEmp.month(),
                missingEmp.empId(),
                "",
                missingEmp.empName(),
                missingEmp.empEmail(),
                missingEmp.empPositionId(),
                "SUP-DROPPED",
                "S00000888",
                "Dropped Supervisor",
                "POS-DROPPED",
                missingEmp.srManagerId(),
                missingEmp.srManagerCcgid(),
                missingEmp.srManagerName(),
                missingEmp.srManagerPositionId(),
                missingEmp.domainHeadId(),
                missingEmp.domainHeadCcgid(),
                missingEmp.domainHeadName(),
                missingEmp.domainHeadPositionId(),
                missingEmp.center(),
                missingEmp.site(),
                missingEmp.domain(),
                missingEmp.pl1(),
                missingEmp.pl2(),
                missingEmp.pl3Code(),
                missingEmp.pl3Name(),
                missingEmp.carrier(),
                missingEmp.customerCountry(),
                missingEmp.hc(),
                missingEmp.managementOrProduction(),
                missingEmp.costType(),
                missingEmp.empJobRole());
        ReportRow kept = row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive");

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(missingEmp, kept),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S00000001", "S00000002");
        assertThat(result.people()).extracting(OrgPerson::getCcgid).doesNotContain("S00000888", "S00000999");
        assertThat(result.positions()).extracting(OrgPosition::getPositionId).contains("EMP-POS-1");
        assertThat(result.positions()).extracting(OrgPosition::getPositionId).doesNotContain("EMP-POS-9", "POS-DROPPED");
        assertThat(result.issues())
                .extracting(SourceIssue::getCode, SourceIssue::getMessage)
                .contains(org.assertj.core.groups.Tuple.tuple("MISSING_FIELD", "Missing emp_ccgid."));
        assertThat(result.issues()).extracting(SourceIssue::getCode).doesNotContain("EMPTY_FILE");
        assertThat(result.issues())
                .filteredOn(issue -> "MISSING_FIELD".equals(issue.getCode())
                        && "Missing emp_ccgid.".equals(issue.getMessage()))
                .allMatch(issue -> TimesheetRowValidator.isAdvisory(issue, "DAILY"));
    }

    @Test
    void fillsSupervisorFromProductionColumnsWhenMissingOwnRow() {
        UUID runId = UUID.randomUUID();
        ReportRow agent = new ReportRow(
                2,
                LocalDate.of(2026, 7, 27),
                null,
                "EMP-1",
                "S00000001",
                "Agent One",
                "s00000001@dev.local",
                "EMP-POS-1",
                "SUP-DONNA",
                "S01031707",
                "DONG Donna",
                "273656",
                "SRM-1",
                "S00000003",
                "Manager One",
                "POS-SRM-1",
                "DH-1",
                "S00000004",
                "Head One",
                "POS-DH-1",
                "GBS INDIA",
                "Site",
                "Finance",
                "PL1",
                "PL2",
                "PL3",
                "PL3 Name",
                "CMA",
                "MY",
                new HcValue(BigDecimal.ONE, false),
                "production",
                "productive",
                null);

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(agent), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.people()).extracting(OrgPerson::getCcgid).contains("S01031707");
        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId)
                .contains(org.assertj.core.groups.Tuple.tuple("S01031707", "273656"));
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("273656", "SUPERVISOR"));
    }

    @Test
    void dropsAgentWhenTheSamePositionIsAlsoAManager() {
        UUID runId = UUID.randomUUID();
        ReportRow manager = productionRow("S00770342", "EMP-ELODIE", "CHENG Elodie", "172776", "172776");

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(manager), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("172776", "SUPERVISOR"))
                .doesNotContain(org.assertj.core.groups.Tuple.tuple("172776", "AGENT"));
        assertThat(result.seats())
                .filteredOn(seat -> "172776".equals(seat.getPositionId()))
                .extracting(OrgSeat::getRoleType)
                .doesNotContain("AGENT");
        assertThat(parentIds(result, "172776", "SUPERVISOR")).contains("POS-SRM-1");
    }

    @Test
    void writesOneDomainHeadSeatWhenTheFileRepeatsThatPerson() {
        UUID runId = UUID.randomUUID();
        ReportRow first = row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive");
        ReportRow second = row("S00000009", "EMP-9", "Agent Nine", "EMP-POS-9", "production", "productive");

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(first, second), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.seats())
                .filteredOn(seat -> "DOMAIN_HEAD".equals(seat.getRoleType()))
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("S00000004", "POS-DH-1"));
    }

    @Test
    void uppercasesTheDomainHeadCcgid() {
        UUID runId = UUID.randomUUID();
        ReportRow source = withDomainHead(
                row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive"),
                "dh-1",
                "s00000004",
                "Head One",
                "POS-DH-1");

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(source), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.seats())
                .filteredOn(seat -> "DOMAIN_HEAD".equals(seat.getRoleType()))
                .extracting(OrgSeat::getCcgid)
                .containsExactly("S00000004");
    }

    @Test
    void keepsTheDomainHeadSeatWhenTheRowIsNotProduction() {
        UUID runId = UUID.randomUUID();
        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(managementRow("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "POS-SUP-1")),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId, OrgSeat::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("S00000004", "POS-DH-1", "DOMAIN_HEAD"));
    }

    @Test
    void dropsTheAgentSeatWhenThatPositionIsAlsoTheDomainHead() {
        UUID runId = UUID.randomUUID();
        ReportRow source = withDomainHead(
                row("S00659762", "1076312", "GONZALEZ Maria Fernanda", "787932", "production", "productive"),
                "1076312",
                "S00659762",
                "GONZALEZ Maria Fernanda",
                "787932");

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(source), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("787932", "DOMAIN_HEAD"))
                .doesNotContain(org.assertj.core.groups.Tuple.tuple("787932", "AGENT"));
        assertThat(result.seats())
                .filteredOn(seat -> "787932".equals(seat.getPositionId()))
                .extracting(OrgSeat::getCcgid, OrgSeat::getRoleType)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "DOMAIN_HEAD"));
    }

    @Test
    void keepsTheSupervisorSeatWhenThatPositionIsAlsoTheDomainHead() {
        UUID runId = UUID.randomUUID();
        ReportRow source = new ReportRow(
                2,
                LocalDate.of(2026, 7, 27),
                null,
                "EMP-1",
                "S00000001",
                "Agent One",
                "s00000001@dev.local",
                "EMP-POS-1",
                "SUP-1",
                "S00659762",
                "GONZALEZ Maria Fernanda",
                "787932",
                "SRM-1",
                "S00000003",
                "Manager One",
                "POS-SRM-1",
                "DH-1",
                "S00659762",
                "GONZALEZ Maria Fernanda",
                "787932",
                "GBS COSTA RICA",
                "Site",
                "CUSTOMER CARE",
                "PL1",
                "PL2",
                "PL3",
                "PL3 Name",
                "CMA",
                "CR",
                new HcValue(BigDecimal.ONE, false),
                "production",
                "productive",
                null);

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(source), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.seats())
                .filteredOn(seat -> "787932".equals(seat.getPositionId()))
                .extracting(OrgSeat::getCcgid, OrgSeat::getRoleType)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("S00659762", "SUPERVISOR"),
                        org.assertj.core.groups.Tuple.tuple("S00659762", "DOMAIN_HEAD"));
        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId, OrgSeat::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("S00000001", "EMP-POS-1", "AGENT"));
    }

    @Test
    void skipsADomainHeadSeatWhenNameCcgidOrPositionIsMissing() {
        UUID runId = UUID.randomUUID();
        ReportRow noName = withDomainHead(
                row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive"),
                "DH-1",
                "S00000004",
                "",
                "POS-NO-NAME");
        ReportRow noCcgid = withDomainHead(
                row("S00000009", "EMP-9", "Agent Nine", "EMP-POS-9", "production", "productive"),
                "DH-2",
                "",
                "Head Two",
                "POS-NO-CCGID");
        ReportRow noPosition = withDomainHead(
                row("S00000008", "EMP-8", "Agent Eight", "EMP-POS-8", "production", "productive"),
                "DH-3",
                "S00000006",
                "Head Three",
                "");

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId,
                List.of(noName, noCcgid, noPosition),
                Instant.parse("2026-08-23T00:00:00Z"),
                null,
                RST_YES);

        assertThat(result.seats())
                .extracting(OrgSeat::getRoleType)
                .doesNotContain("DOMAIN_HEAD");
        assertThat(result.people()).extracting(OrgPerson::getCcgid).doesNotContain("S00000004", "S00000006");
        assertThat(result.positions())
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("POS-NO-NAME", "DOMAIN_HEAD"),
                        org.assertj.core.groups.Tuple.tuple("POS-NO-CCGID", "DOMAIN_HEAD"));
    }

    @Test
    void dropsADomainHeadThatArrivesOnlyOnAnIncompleteEmployeeRow() {
        UUID runId = UUID.randomUUID();
        ReportRow dropped = withDomainHead(
                row("S00000999", "EMP-9", "Dropped Agent", "EMP-POS-9", "production", "productive"),
                "DH-DROPPED",
                "S00000888",
                "Dropped Head",
                "POS-DROPPED-DH");
        dropped = new ReportRow(
                dropped.sourceRow(),
                dropped.date(),
                dropped.month(),
                dropped.empId(),
                "",
                dropped.empName(),
                dropped.empEmail(),
                dropped.empPositionId(),
                dropped.supervisorId(),
                dropped.supervisorCcgid(),
                dropped.supervisorName(),
                dropped.supervisorPositionId(),
                dropped.srManagerId(),
                dropped.srManagerCcgid(),
                dropped.srManagerName(),
                dropped.srManagerPositionId(),
                dropped.domainHeadId(),
                dropped.domainHeadCcgid(),
                dropped.domainHeadName(),
                dropped.domainHeadPositionId(),
                dropped.center(),
                dropped.site(),
                dropped.domain(),
                dropped.pl1(),
                dropped.pl2(),
                dropped.pl3Code(),
                dropped.pl3Name(),
                dropped.carrier(),
                dropped.customerCountry(),
                dropped.hc(),
                dropped.managementOrProduction(),
                dropped.costType(),
                dropped.empJobRole());
        ReportRow kept = row("S00000001", "EMP-1", "Agent One", "EMP-POS-1", "production", "productive");

        TimesheetDailyCalculator.Result result = calculator.compute(
                runId, List.of(dropped, kept), Instant.parse("2026-08-23T00:00:00Z"), null, RST_YES);

        assertThat(result.seats())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId, OrgSeat::getRoleType)
                .contains(org.assertj.core.groups.Tuple.tuple("S00000004", "POS-DH-1", "DOMAIN_HEAD"))
                .doesNotContain(org.assertj.core.groups.Tuple.tuple("S00000888", "POS-DROPPED-DH", "DOMAIN_HEAD"));
        assertThat(result.people()).extracting(OrgPerson::getCcgid).doesNotContain("S00000888");
    }

    private static ReportRow withDomainHead(
            ReportRow row, String id, String ccgid, String name, String positionId) {
        return new ReportRow(
                row.sourceRow(),
                row.date(),
                row.month(),
                row.empId(),
                row.empCcgid(),
                row.empName(),
                row.empEmail(),
                row.empPositionId(),
                row.supervisorId(),
                row.supervisorCcgid(),
                row.supervisorName(),
                row.supervisorPositionId(),
                row.srManagerId(),
                row.srManagerCcgid(),
                row.srManagerName(),
                row.srManagerPositionId(),
                id,
                ccgid,
                name,
                positionId,
                row.center(),
                row.site(),
                row.domain(),
                row.pl1(),
                row.pl2(),
                row.pl3Code(),
                row.pl3Name(),
                row.carrier(),
                row.customerCountry(),
                row.hc(),
                row.managementOrProduction(),
                row.costType(),
                row.empJobRole());
    }

    private static List<String> parentIds(
            TimesheetDailyCalculator.Result result, String positionId, String roleType) {
        return result.parents().stream()
                .filter(edge -> positionId.equals(edge.getPositionId()) && roleType.equals(edge.getRoleType()))
                .map(OrgPositionParent::getParentPositionId)
                .toList();
    }

    private static ReportRow productionRow(
            String empCcgid, String empId, String empName, String empPositionId, String supervisorPositionId) {
        return row(
                empCcgid,
                empId,
                empName,
                empPositionId,
                "production",
                "productive",
                "SRM-1",
                "GBS INDIA",
                supervisorPositionId);
    }

    private static ReportRow dualParentRow(
            String empCcgid, String empId, String empName, String empPositionId, String supervisorPositionId) {
        return new ReportRow(
                3,
                LocalDate.of(2026, 7, 27),
                null,
                empId,
                empCcgid,
                empName,
                empCcgid.toLowerCase() + "@dev.local",
                empPositionId,
                "SUP-2",
                "S00000007",
                "Supervisor Two",
                supervisorPositionId,
                "SRM-1",
                "S00000003",
                "Manager One",
                "POS-SRM-1",
                "DH-1",
                "S00000004",
                "Head One",
                "POS-DH-1",
                "GBS INDIA",
                "Site",
                "Finance",
                "PL1",
                "PL2",
                "PL3",
                "PL3 Name",
                "CMA",
                "MY",
                new HcValue(BigDecimal.ONE, false),
                "production",
                "productive",
                null);
    }

    private static ReportRow managementRow(
            String empCcgid, String empId, String empName, String empPositionId, String supervisorPositionId) {
        return row(
                empCcgid,
                empId,
                empName,
                empPositionId,
                "management",
                "non-productive",
                "SRM-1",
                "GBS INDIA",
                supervisorPositionId);
    }

    private static ReportRow row(
            String empCcgid,
            String empId,
            String empName,
            String empPositionId,
            String managementOrProduction,
            String costType) {
        return row(empCcgid, empId, empName, empPositionId, managementOrProduction, costType, "SRM-1", "GBS INDIA");
    }

    private static ReportRow row(
            String empCcgid,
            String empId,
            String empName,
            String empPositionId,
            String managementOrProduction,
            String costType,
            String srManagerId) {
        return row(
                empCcgid,
                empId,
                empName,
                empPositionId,
                managementOrProduction,
                costType,
                srManagerId,
                "GBS INDIA");
    }

    private static ReportRow row(
            String empCcgid,
            String empId,
            String empName,
            String empPositionId,
            String managementOrProduction,
            String costType,
            String srManagerId,
            String center) {
        return row(
                empCcgid,
                empId,
                empName,
                empPositionId,
                managementOrProduction,
                costType,
                srManagerId,
                center,
                "POS-SUP-1");
    }

    private static ReportRow row(
            String empCcgid,
            String empId,
            String empName,
            String empPositionId,
            String managementOrProduction,
            String costType,
            String srManagerId,
            String center,
            String supervisorPositionId) {
        return row(
                empCcgid,
                empId,
                empName,
                empPositionId,
                managementOrProduction,
                costType,
                srManagerId,
                center,
                supervisorPositionId,
                null);
    }

    private static ReportRow row(
            String empCcgid,
            String empId,
            String empName,
            String empPositionId,
            String managementOrProduction,
            String costType,
            String srManagerId,
            String center,
            String supervisorPositionId,
            String empJobRole) {
        return new ReportRow(
                2,
                LocalDate.of(2026, 7, 27),
                null,
                empId,
                empCcgid,
                empName,
                empCcgid.toLowerCase() + "@dev.local",
                empPositionId,
                "SUP-1",
                "S00000002",
                "Supervisor One",
                supervisorPositionId,
                srManagerId,
                "S00000003",
                "Manager One",
                "POS-SRM-1",
                "DH-1",
                "S00000004",
                "Head One",
                "POS-DH-1",
                center,
                "Site",
                "Finance",
                "PL1",
                "PL2",
                "PL3",
                "PL3 Name",
                "CMA",
                "MY",
                new HcValue(BigDecimal.ONE, false),
                managementOrProduction,
                costType,
                empJobRole);
    }
}
