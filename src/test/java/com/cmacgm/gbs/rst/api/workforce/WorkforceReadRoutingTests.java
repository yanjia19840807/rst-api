package com.cmacgm.gbs.rst.api.workforce;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterDeliveryHc;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.CenterDeliveryHcRepository;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetAlignment;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.ProductSeat;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.Occupant;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPositionParent;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.ProcessScope;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPersonRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionParentRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgSeatRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.ProcessScopeRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class WorkforceReadRoutingTests {

    private static final UUID SNAPSHOT = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static final List<TimesheetAlignment.Key> KPI_KEYS =
            List.of(new TimesheetAlignment.Key("CMA", "INMAA", "IN"));

    @Mock
    private SourceSnapshotRepository snapshots;
    @Mock
    private OrgPersonRepository people;
    @Mock
    private OrgSeatRepository seats;
    @Mock
    private OrgPositionRepository positions;
    @Mock
    private OrgPositionParentRepository parents;
    @Mock
    private ProcessScopeRepository processes;
    @Mock
    private CenterDeliveryHcRepository deliveryHc;
    @Mock
    private CenterSourceService centerSources;
    @Mock
    private TimesheetReadService timesheet;

    private MyHrWorkforceSource myHr;
    private WorkforceRead workforce;

    @BeforeEach
    void setUp() {
        myHr = new MyHrWorkforceSource(
                snapshots, people, seats, positions, parents, processes, deliveryHc, centerSources);
        workforce = new WorkforceRead(timesheet, myHr, centerSources);
        lenient().when(people.findActiveMyHrByCcgid(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void supervisorHierarchyIsEveryCurrentSkpiProcessOfTheCenter() {
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(people.findActiveMyHrByCcgid("SUP001")).thenReturn(Optional.of(person("SUP001")));
        when(seats.findActiveMyHrPositionIdsByCcgidAndRole("SUP001", "SUPERVISOR"))
                .thenReturn(List.of("POS-SUP"));
        when(processes.findActiveSharedByCenter("GBS INDIA")).thenReturn(List.of(
                ProcessScope.create(SNAPSHOT, "GBS INDIA", "PL3-A", "Process A", "Finance", "L1", "L2"),
                ProcessScope.create(SNAPSHOT, "GBS INDIA", "PL3-B", "Process B", "Finance", "L1", "L2")));

        var rows = myHr.supervisorHierarchy("SUP001");

        assertThat(rows).extracting(row -> row.pl3Code()).containsExactly("PL3-A", "PL3-B");
        assertThat(rows).allMatch(row -> "POS-SUP".equals(row.supervisorPositionId()));
        assertThat(rows).allMatch(row -> "GBS INDIA".equals(row.center()));
    }

    @Test
    void kpisUseCenterDeliveryHcForTheSelectedCountries() {
        when(deliveryHc.findActiveByCenterAndPl3("GBS INDIA", "PL3-A")).thenReturn(List.of(
                CenterDeliveryHc.create(SNAPSHOT, "GBS INDIA", "PL3-A", "CMA", "INMAA", "IN", new BigDecimal("4")),
                CenterDeliveryHc.create(SNAPSHOT, "GBS INDIA", "PL3-A", "CMA", "INBOM", "FR", new BigDecimal("6"))));

        var rows = myHr.kpis("GBS INDIA", "PL3-A", List.of("IN"));

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().customerCountry()).isEqualTo("IN");
        assertThat(rows.getFirst().deliveryHc()).isEqualByComparingTo("4");
    }

    @Test
    void agentCanUseRequiresTheSeatParentAndACurrentProcess() {
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(people.findActiveMyHrByCcgid("AGT001")).thenReturn(Optional.of(person("AGT001")));
        when(processes.existsActiveShared("GBS INDIA", "PL3-A")).thenReturn(true);
        when(seats.findActiveMyHrByCcgidIn(List.of("AGT001"))).thenReturn(List.of(
                OrgSeat.create(SNAPSHOT, "AGT001", "POS-AGT", "AGENT")));
        when(parents.findMyHrByPositionId("POS-AGT")).thenReturn(List.of(
                OrgPositionParent.create(SNAPSHOT, "POS-AGT", "AGENT", "POS-SUP", "SUPERVISOR")));

        assertThat(myHr.agentCanUse("AGT001", "POS-SUP", "PL3-A", "GBS INDIA")).isTrue();
        assertThat(myHr.agentCanUse("AGT001", "POS-OTHER", "PL3-A", "GBS INDIA")).isFalse();
    }

    @Test
    void leftoverDailySeatInAMyHrCenterIsNotALoginSeat() {
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(timesheet.findActivePerson("IND001")).thenReturn(Optional.of(person("IND001")));

        assertThat(workforce.findActiveProductSeat("IND001")).isEmpty();
        verify(timesheet, never()).findActiveProductSeat(anyString());
    }

    @Test
    void timesheetPositionKeepsItsDailyOccupantWhenMyHrHasTheSameId() {
        when(centerSources.centersWith(CenterSource.MYHR_SKPI)).thenReturn(Set.of("GBS INDIA"));
        when(timesheet.dailyPositionIdsOutside(List.of("293181"), Set.of("GBS INDIA")))
                .thenReturn(Set.of("293181"));
        when(timesheet.occupants(List.of("293181"))).thenReturn(Map.of(
                "293181", new Occupant("293181", "S10054233", "VASQUEZ Chardy")));
        when(timesheet.roleTypesByPosition(List.of("293181")))
                .thenReturn(Map.of("293181", List.of("AGENT")));

        assertThat(workforce.occupants(List.of("293181")).get("293181").name()).isEqualTo("VASQUEZ Chardy");
        assertThat(workforce.roleTypesByPosition(List.of("293181")).get("293181")).containsExactly("AGENT");
        verify(seats, never()).findActiveMyHrByPositionIdIn(any());
    }

    @Test
    void myHrPositionIsNotReadFromDaily() {
        when(centerSources.centersWith(CenterSource.MYHR_SKPI)).thenReturn(Set.of("GBS INDIA"));
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(timesheet.dailyPositionIdsOutside(List.of("POS-IND"), Set.of("GBS INDIA")))
                .thenReturn(Set.of());
        when(positions.findActiveMyHrByPositionId("POS-IND")).thenReturn(List.of(
                OrgPosition.create(SNAPSHOT, "POS-IND", "SUPERVISOR", "GBS INDIA")));
        when(people.findActiveMyHrByPositionId("POS-IND")).thenReturn(List.of(person("IND001")));
        when(seats.findActiveMyHrByPositionIdIn(List.of("POS-IND")))
                .thenReturn(List.of(OrgSeat.create(SNAPSHOT, "IND001", "POS-IND", "SUPERVISOR")));
        when(people.findMyHrByCcgidIn(List.of("IND001"))).thenReturn(List.of(person("IND001")));

        assertThat(workforce.occupants(List.of("POS-IND")).get("POS-IND").name()).isEqualTo("IND001");
        assertThat(workforce.occupant("POS-IND").name()).isEqualTo("IND001");
        verify(timesheet, never()).occupants(any());
        verify(timesheet, never()).occupant(anyString());
    }

    @Test
    void centerScopedReadsStayOnTheConfiguredSource() {
        when(centerSources.sourceMode("GBS COSTA RICA")).thenReturn(CenterSource.TIMESHEET);
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(timesheet.occupants(List.of("293181"))).thenReturn(Map.of(
                "293181", new Occupant("293181", "S10054233", "VASQUEZ Chardy")));
        when(timesheet.roleTypesByPosition(List.of("293181")))
                .thenReturn(Map.of("293181", List.of("AGENT")));
        when(positions.findActiveMyHrByPositionIdIn(List.of("POS-IND")))
                .thenReturn(List.of(OrgPosition.create(SNAPSHOT, "POS-IND", "SUPERVISOR")));
        when(seats.findActiveMyHrByPositionIdIn(List.of("POS-IND")))
                .thenReturn(List.of(OrgSeat.create(SNAPSHOT, "IND001", "POS-IND", "SUPERVISOR")));
        when(people.findMyHrByCcgidIn(List.of("IND001"))).thenReturn(List.of(person("IND001")));

        assertThat(workforce.occupants("GBS COSTA RICA", List.of("293181")).get("293181").name())
                .isEqualTo("VASQUEZ Chardy");
        assertThat(workforce.roleTypesByPosition("GBS COSTA RICA", List.of("293181")).get("293181"))
                .containsExactly("AGENT");
        assertThat(workforce.occupants("GBS INDIA", List.of("POS-IND")).get("POS-IND").name())
                .isEqualTo("IND001");
        assertThat(workforce.roleTypesByPosition("GBS INDIA", List.of("POS-IND")).get("POS-IND"))
                .containsExactly("SUPERVISOR");
        verify(timesheet, never()).occupants(eq(List.of("POS-IND")));
        verify(seats, never()).findActiveMyHrByPositionIdIn(eq(List.of("293181")));
    }

    @Test
    void blankAndEmptyPositionLookupsDoNotCrossSources() {
        assertThat(workforce.occupants(List.of())).isEmpty();
        assertThat(workforce.occupants("GBS COSTA RICA", Arrays.asList(" ", null))).isEmpty();
        assertThat(workforce.roleTypesByPosition(List.of())).isEmpty();
        assertThat(workforce.occupant("  ")).isNull();
        assertThat(workforce.occupant(null)).isNull();
        assertThat(workforce.parentPositionId(" ")).isNull();
        assertThat(workforce.roleTypesOfPosition(null)).isEmpty();
        verify(timesheet, never()).occupants(any());
        verify(timesheet, never()).positionIdsInCenters(any(), any());
    }

    @Test
    void toolkitScopeAgentsUseMyHrReportingWithoutRequiringAnOccupiedSupervisorSeat() {
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(processes.existsActiveShared("GBS INDIA", "PL3-A")).thenReturn(true);
        when(people.findMyHrAgentsReportingTo("POS-SUP", "GBS INDIA")).thenReturn(List.of(
                new com.cmacgm.gbs.rst.api.workforce.ScopeAgent("AGT001", "Agent One", "POS-AGT")));

        var view = workforce.toolkitScopeAgents("POS-SUP", "PL3-A", "GBS INDIA");

        assertThat(view.sourceMode()).isEqualTo(CenterSource.MYHR_SKPI);
        assertThat(view.processInScope()).isTrue();
        assertThat(view.emptyReason()).isNull();
        assertThat(view.agents()).extracting(agent -> agent.ccgid()).containsExactly("AGT001");
        verify(timesheet, never()).agentsReportingTo(anyString(), anyString());
        // processInScope must not go through positionHasScope (occupied Supervisor seat).
        verify(seats, never()).findActiveMyHrByPositionId(anyString());
    }

    @Test
    void toolkitScopeAgentsStayEmptyWhenTheProcessLeftScope() {
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(processes.existsActiveShared("GBS INDIA", "PL3-A")).thenReturn(false);

        var view = workforce.toolkitScopeAgents("POS-SUP", "PL3-A", "GBS INDIA");

        assertThat(view.processInScope()).isFalse();
        assertThat(view.emptyReason()).isEqualTo("PROCESS_OUT_OF_SCOPE");
        assertThat(view.agents()).isEmpty();
        verify(people, never()).findMyHrAgentsReportingTo(anyString(), anyString());
    }

    @Test
    void toolkitScopeAgentsReportNoAgentsWhenMyHrProcessRemainsButNobodyReports() {
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(processes.existsActiveShared("GBS INDIA", "PL3-A")).thenReturn(true);
        when(people.findMyHrAgentsReportingTo("POS-SUP", "GBS INDIA")).thenReturn(List.of());

        var view = workforce.toolkitScopeAgents("POS-SUP", "PL3-A", "GBS INDIA");

        assertThat(view.processInScope()).isTrue();
        assertThat(view.emptyReason()).isEqualTo("NO_AGENTS");
        assertThat(view.agents()).isEmpty();
    }

    @Test
    void dailySeatInATimesheetCenterStaysAvailable() {
        when(timesheet.findActiveProductSeat("CHN001")).thenReturn(Optional.of(
                new ProductSeat(Set.of("AGENT"), "GBS CHINA", "Daily Agent", "daily@dev.local")));
        when(centerSources.sourceMode("GBS CHINA")).thenReturn(CenterSource.TIMESHEET);

        assertThat(workforce.findActiveProductSeat("CHN001")).isPresent();
    }

    @Test
    void positionHasScopeAllowsVacantSupervisorAnchoredByReportingAgents() {
        when(processes.existsActiveShared("GBS INDIA", "PL3-A")).thenReturn(true);
        when(positions.findActiveMyHrByPositionId("POS-SUP")).thenReturn(List.of(
                OrgPosition.create(SNAPSHOT, "POS-SUP", "SUPERVISOR", "GBS INDIA")));

        assertThat(myHr.positionHasScope("POS-SUP", "PL3-A", "GBS INDIA")).isTrue();
        verify(seats, never()).findActiveMyHrByPositionId("POS-SUP");
        verify(people, never()).findActiveMyHrByPositionId("POS-SUP");
    }

    @Test
    void alignmentAcceptsAVacantSupervisorPosition() {
        stubAlignmentScope(OrgPosition.create(SNAPSHOT, "POS-SUP", "SUPERVISOR", "GBS INDIA"));
        when(deliveryHc.findActiveByCenterAndPl3("GBS INDIA", "PL3-A")).thenReturn(List.of(
                CenterDeliveryHc.create(SNAPSHOT, "GBS INDIA", "PL3-A", "CMA", "INMAA", "IN", new BigDecimal("4"))));

        var alignment = workforce.align("GBS INDIA", "POS-SUP", "PL3-A", KPI_KEYS);

        assertThat(alignment.structuralDrift()).isFalse();
        assertThat(alignment.currentDeliveryHc()).isEqualByComparingTo("4");
    }

    @Test
    void alignmentIsOutOfScopeWhenTheSupervisorPositionIsGone() {
        stubAlignmentScope();

        assertThat(workforce.align("GBS INDIA", "POS-SUP", "PL3-A", KPI_KEYS).outOfScope()).isTrue();
    }

    @Test
    void alignmentIsOutOfScopeWhenThePositionIsNoLongerASupervisor() {
        stubAlignmentScope(OrgPosition.create(SNAPSHOT, "POS-SUP", "AGENT", "GBS INDIA"));

        assertThat(workforce.align("GBS INDIA", "POS-SUP", "PL3-A", KPI_KEYS).outOfScope()).isTrue();
    }

    @Test
    void alignmentIsOutOfScopeWhenTheSupervisorPositionMovedToAnotherCenter() {
        stubAlignmentScope(OrgPosition.create(SNAPSHOT, "POS-SUP", "SUPERVISOR", "GBS LEBANON"));

        assertThat(workforce.align("GBS INDIA", "POS-SUP", "PL3-A", KPI_KEYS).outOfScope()).isTrue();
    }

    private void stubAlignmentScope(OrgPosition... supervisorPositions) {
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(processes.existsActiveShared("GBS INDIA", "PL3-A")).thenReturn(true);
        when(positions.findActiveMyHrByPositionId("POS-SUP")).thenReturn(List.of(supervisorPositions));
    }

    @Test
    void hierarchyForPositionResolvesCenterWhenSupervisorSeatIsVacant() {
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(positions.findActiveMyHrByPositionId("POS-SUP")).thenReturn(List.of(
                OrgPosition.create(SNAPSHOT, "POS-SUP", "SUPERVISOR", "GBS INDIA")));
        when(processes.findActiveSharedByCenter("GBS INDIA")).thenReturn(List.of(
                ProcessScope.create(SNAPSHOT, "GBS INDIA", "PL3-A", "Process A", "Finance", "L1", "L2")));

        var rows = myHr.hierarchyForPosition("POS-SUP");

        assertThat(rows).extracting(row -> row.pl3Code()).containsExactly("PL3-A");
        assertThat(rows).allMatch(row -> "POS-SUP".equals(row.supervisorPositionId()));
        assertThat(rows).allMatch(row -> "GBS INDIA".equals(row.center()));
    }

    @Test
    void residualDailyPersonInMyHrCenterIsIgnored() {
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(people.findActiveMyHrByCcgid("RESIDUAL001")).thenReturn(Optional.empty());
        when(timesheet.findActivePerson("RESIDUAL001")).thenReturn(Optional.of(person("RESIDUAL001")));

        assertThat(workforce.usesMyHr("RESIDUAL001")).isFalse();
        assertThat(workforce.usesTimesheet("RESIDUAL001")).isFalse();
        assertThat(workforce.findActivePerson("RESIDUAL001")).isEmpty();
        assertThat(workforce.findActiveCenter("RESIDUAL001")).isEmpty();
        assertThat(workforce.findActiveProductSeat("RESIDUAL001")).isEmpty();
        assertThat(workforce.heldPositionIds("RESIDUAL001")).isEmpty();
        verify(timesheet, never()).heldPositionIds(anyString());
        verify(timesheet, never()).findActiveProductSeat(anyString());
    }

    @Test
    void positionInCenterStaysOnTheConfiguredSource() {
        when(centerSources.sourceMode("GBS CHINA")).thenReturn(CenterSource.TIMESHEET);
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(timesheet.positionInCenter("GBS CHINA", "POS-VACANT")).thenReturn(true);
        when(positions.findActiveMyHrByPositionId("POS-IND")).thenReturn(List.of(
                OrgPosition.create(SNAPSHOT, "POS-IND", "SUPERVISOR", "GBS INDIA")));

        assertThat(workforce.positionInCenter("GBS CHINA", "POS-VACANT")).isTrue();
        assertThat(workforce.positionInCenter("GBS INDIA", "POS-IND")).isTrue();
        verify(timesheet, never()).positionInCenter(eq("GBS INDIA"), anyString());
        verify(positions, never()).findActiveMyHrByPositionId("POS-VACANT");
    }

    @Test
    void occupantInCenterStaysOnTheConfiguredSource() {
        when(centerSources.sourceMode("GBS CHINA")).thenReturn(CenterSource.TIMESHEET);
        when(centerSources.sourceMode("GBS INDIA")).thenReturn(CenterSource.MYHR_SKPI);
        when(timesheet.occupantInCenter("GBS CHINA", "POS-CHN"))
                .thenReturn(new Occupant("POS-CHN", "CHN001", "China Supervisor"));
        when(people.findActiveMyHrByPositionId("POS-IND")).thenReturn(List.of(person("IND001")));

        assertThat(workforce.occupantInCenter("GBS CHINA", "POS-CHN").name()).isEqualTo("China Supervisor");
        assertThat(workforce.occupantInCenter("GBS INDIA", "POS-IND").ccgid()).isEqualTo("IND001");
        verify(timesheet, never()).occupantInCenter(eq("GBS INDIA"), anyString());
        verify(timesheet, never()).occupant(anyString());
    }

    @Test
    void hierarchyForPositionDoesNotFallThroughToTimesheet() {
        when(centerSources.centersWith(CenterSource.MYHR_SKPI)).thenReturn(Set.of());
        when(timesheet.dailyPositionIdsOutside(List.of("POS-ORPHAN"), Set.of())).thenReturn(Set.of());
        when(people.findActiveMyHrByCcgid("POS-ORPHAN")).thenReturn(Optional.empty());
        when(positions.findActiveMyHrByPositionId("POS-ORPHAN")).thenReturn(List.of());

        assertThat(workforce.hierarchyForPosition("POS-ORPHAN")).isEmpty();
        verify(timesheet, never()).hierarchyForPosition(anyString());
    }

    private static OrgPerson person(String ccgid) {
        return OrgPerson.create(SNAPSHOT, ccgid, "E1", "GBS INDIA", ccgid, ccgid + "@dev.local", "Agent");
    }
}
