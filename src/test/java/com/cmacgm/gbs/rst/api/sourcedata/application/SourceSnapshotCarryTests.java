package com.cmacgm.gbs.rst.api.sourcedata.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterDeliveryHc;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPositionParent;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.ProcessScope;
import org.junit.jupiter.api.Test;

class SourceSnapshotCarryTests {

    @Test
    void keptCenterComesForwardAndReplacedCenterDoesNot() {
        UUID previous = UUID.randomUUID();
        UUID next = UUID.randomUUID();
        List<OrgPerson> people = new ArrayList<>();
        people.add(OrgPerson.create(next, "S-NEW", null, "GBS INDIA", "New", null, null));
        List<OrgSeat> seats = new ArrayList<>();
        List<OrgPosition> positions = new ArrayList<>();
        positions.add(OrgPosition.create(next, "100", "AGENT"));
        List<OrgPositionParent> edges = new ArrayList<>();

        SourceSnapshotCarry.addKeptOrg(
                next,
                Set.of("GBS INDIA"),
                Set.of("GBS INDIA", "GBS LEBANON"),
                List.of(
                        OrgPerson.create(previous, "S-OLD", null, "GBS INDIA", "Old India", null, null),
                        OrgPerson.create(previous, "S-KEEP", null, "GBS LEBANON", "Kept", null, null)),
                List.of(OrgSeat.create(previous, "S-KEEP", "200", "AGENT")),
                List.of(
                        OrgPosition.create(previous, "200", "AGENT"),
                        OrgPosition.create(previous, "300", "SUPERVISOR")),
                List.of(OrgPositionParent.create(previous, "200", "AGENT", "300", "SUPERVISOR")),
                people,
                seats,
                positions,
                edges);

        assertThat(people).extracting(OrgPerson::getCcgid).containsExactly("S-NEW", "S-KEEP");
        assertThat(seats).extracting(OrgSeat::getCcgid).containsExactly("S-KEEP");
        assertThat(positions).extracting(OrgPosition::getPositionId).containsExactly("100", "200", "300");
        assertThat(edges).extracting(OrgPositionParent::getPositionId).containsExactly("200");
        assertThat(people).allMatch(person -> next.equals(person.getSyncRunId()));
    }

    @Test
    void keptKpiRowsStayAndReplacedCenterIsDropped() {
        UUID previous = UUID.randomUUID();
        UUID next = UUID.randomUUID();
        List<ProcessScope> processes = new ArrayList<>();
        processes.add(ProcessScope.create(next, "GBS INDIA", "P1", "Process", "Domain", "L1", "L2"));
        List<CenterDeliveryHc> lines = new ArrayList<>();
        lines.add(CenterDeliveryHc.create(next, "GBS INDIA", "P1", "CMA", "SITE1", "IN", BigDecimal.ONE));

        SourceSnapshotCarry.addKeptKpi(
                next,
                Set.of("GBS INDIA"),
                Set.of("GBS INDIA", "GBS LEBANON"),
                List.of(
                        ProcessScope.create(previous, "GBS INDIA", "P9", "Gone", "Domain", "L1", "L2"),
                        ProcessScope.create(previous, "GBS LEBANON", "P2", "Kept", "Domain", "L1", "L2")),
                List.of(CenterDeliveryHc.create(
                        previous, "GBS LEBANON", "P2", "CMA", "SITE2", "LB", BigDecimal.TEN)),
                processes,
                lines);

        assertThat(processes).extracting(ProcessScope::getCenter).containsExactly("GBS INDIA", "GBS LEBANON");
        assertThat(lines).extracting(CenterDeliveryHc::getCenter).containsExactly("GBS INDIA", "GBS LEBANON");
    }

    @Test
    void timesheetCenterIsNotCarriedOnTheSkpiSnapshot() {
        UUID previous = UUID.randomUUID();
        UUID next = UUID.randomUUID();
        List<ProcessScope> processes = new ArrayList<>();
        processes.add(ProcessScope.create(next, "GBS INDIA", "P1", "Process", "Domain", "L1", "L2"));
        List<CenterDeliveryHc> lines = new ArrayList<>();

        SourceSnapshotCarry.addKeptKpi(
                next,
                Set.of("GBS INDIA"),
                Set.of("GBS INDIA"),
                List.of(ProcessScope.create(previous, "GBS CHINA", "P2", "Timesheet leftover", "Domain", "L1", "L2")),
                List.of(CenterDeliveryHc.create(
                        previous, "GBS CHINA", "P2", "CMA", "SITE2", "CN", BigDecimal.TEN)),
                processes,
                lines);

        assertThat(processes).extracting(ProcessScope::getCenter).containsExactly("GBS INDIA");
        assertThat(lines).isEmpty();
    }
}
