package com.cmacgm.gbs.rst.api.domainhead.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.domainhead.domain.CenterDomainHeadAssignee;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadAssigneeRepository;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgReportedDomainHead;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgReportedDomainHeadRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgSeatRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DomainHeadSeatSyncTests {

    private static final UUID SNAPSHOT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String CHINA = "GBS CHINA";
    private static final String INDIA = "GBS INDIA";

    @Mock
    private CenterDomainHeadAssigneeRepository assignees;
    @Mock
    private WorkforceRead workforce;
    @Mock
    private CenterSourceService centerSources;
    @Mock
    private SourceSnapshotRepository snapshots;
    @Mock
    private OrgSeatRepository seats;
    @Mock
    private OrgPositionRepository positions;
    @Mock
    private OrgReportedDomainHeadRepository reported;
    @Mock
    private SourceSnapshot snapshot;
    @Mock
    private LthSeatSync lthSeats;

    private final List<OrgSeat> dhSeats = new ArrayList<>();
    private final List<OrgReportedDomainHead> reportedRows = new ArrayList<>();

    private DomainHeadSeatSync sync;

    @BeforeEach
    void setUp() {
        sync = new DomainHeadSeatSync(
                assignees, workforce, centerSources, snapshots, seats, positions, reported, lthSeats);
        lenient().when(snapshot.getId()).thenReturn(SNAPSHOT);
        lenient().when(seats.findDomainHeadBySnapshot(SNAPSHOT)).thenAnswer(invocation -> List.copyOf(dhSeats));
        lenient().when(seats.deleteDomainHeadSeats(SNAPSHOT)).thenAnswer(invocation -> {
            int count = dhSeats.size();
            dhSeats.clear();
            return count;
        });
        lenient().when(seats.deleteDomainHeadSeatsForCenter(eq(SNAPSHOT), any())).thenAnswer(invocation -> {
            int count = dhSeats.size();
            dhSeats.clear();
            return count;
        });
        lenient().when(seats.save(any())).thenAnswer(invocation -> {
            dhSeats.add(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        lenient().when(reported.findBySnapshotId(SNAPSHOT)).thenAnswer(invocation -> List.copyOf(reportedRows));
        lenient().when(reported.deleteBySnapshotId(SNAPSHOT)).thenAnswer(invocation -> {
            int count = reportedRows.size();
            reportedRows.clear();
            return count;
        });
        lenient().when(reported.deleteStaleForCenter(any(), any(), any())).thenReturn(0);
        lenient().when(reported.save(any())).thenAnswer(invocation -> {
            reportedRows.add(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        lenient().when(positions.findById(any())).thenReturn(Optional.empty());
        lenient().when(positions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void keepsAFileSeatWhenCenterRoleIsEmpty() {
        timesheet();
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of());
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));

        sync.syncFromDaily(CHINA);

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        assertThat(reportedPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
    }

    @Test
    void writesAConfigSeatWhenTheFileNamesNobody() {
        timesheet();
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "CUSTOMER CARE", "174202", 0)));
        when(workforce.boundCcgids(CHINA, "174202")).thenReturn(List.of("S00592862"));

        sync.syncCenter(CHINA);

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00592862", "174202"));
        assertThat(reportedRows).isEmpty();
        verify(seats, never()).findDomainHeadBySnapshot(any());
    }

    @Test
    void keepsOneSeatWhenFileAndCenterRoleNameTheSamePersonAndPosition() {
        timesheet();
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "CUSTOMER CARE", "787932", 0)));
        when(workforce.boundCcgids(CHINA, "787932")).thenReturn(List.of("S00659762"));

        sync.syncFromDaily(CHINA);

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        assertThat(reportedPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
    }

    @Test
    void keepsFileAndConfigPeopleOnDifferentPositions() {
        timesheet();
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "FINANCE", "174202", 0)));
        when(workforce.boundCcgids(CHINA, "174202")).thenReturn(List.of("S00592862"));

        sync.syncFromDaily(CHINA);

        assertThat(seatPairs()).containsExactly(
                org.assertj.core.groups.Tuple.tuple("S00659762", "787932"),
                org.assertj.core.groups.Tuple.tuple("S00592862", "174202"));
    }

    @Test
    void keepsBothPeopleWhenTheyShareTheConfiguredPosition() {
        timesheet();
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "CUSTOMER CARE", "787932", 0)));
        when(workforce.boundCcgids(CHINA, "787932")).thenReturn(List.of("S00592862"));

        sync.syncFromDaily(CHINA);

        assertThat(seatPairs()).containsExactly(
                org.assertj.core.groups.Tuple.tuple("S00659762", "787932"),
                org.assertj.core.groups.Tuple.tuple("S00592862", "787932"));
    }

    @Test
    void writesOneSeatPerOccupantWhenDomainsShareAPosition() {
        timesheet();
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "CUSTOMER CARE", "POS-1", 0),
                CenterDomainHeadAssignee.create(CHINA, "FINANCE", "POS-1", 0)));
        when(workforce.boundCcgids(CHINA, "POS-1")).thenReturn(List.of("S00000002", "S00000001"));

        sync.syncCenter(CHINA);

        assertThat(seatPairs()).containsExactly(
                org.assertj.core.groups.Tuple.tuple("S00000002", "POS-1"),
                org.assertj.core.groups.Tuple.tuple("S00000001", "POS-1"));
        verify(positions).save(any(OrgPosition.class));
    }

    @Test
    void keepsTheFileSeatAfterCenterRoleIsCleared() {
        timesheet();
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "FINANCE", "174202", 0)));
        when(workforce.boundCcgids(CHINA, "174202")).thenReturn(List.of("S00592862"));
        sync.syncFromDaily(CHINA);

        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of());
        sync.syncCenter(CHINA);

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        assertThat(reportedPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        verify(seats).findDomainHeadBySnapshot(SNAPSHOT);
    }

    @Test
    void addsAConfigSeatLaterWithoutDroppingTheFileSeat() {
        timesheet();
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of());
        sync.syncFromDaily(CHINA);

        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "FINANCE", "174202", 0)));
        when(workforce.boundCcgids(CHINA, "174202")).thenReturn(List.of("S00592862"));
        sync.syncCenter(CHINA);

        assertThat(seatPairs()).containsExactly(
                org.assertj.core.groups.Tuple.tuple("S00659762", "787932"),
                org.assertj.core.groups.Tuple.tuple("S00592862", "174202"));
        assertThat(reportedPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
    }

    @Test
    void dropsAFilePersonWhoIsAbsentFromTheNextDaily() {
        timesheet();
        reportedRows.add(OrgReportedDomainHead.create(SNAPSHOT, "S00000099", "POS-OLD"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "FINANCE", "174202", 0)));
        when(workforce.boundCcgids(CHINA, "174202")).thenReturn(List.of("S00592862"));

        sync.syncFromDaily(CHINA);

        assertThat(reportedPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        assertThat(seatPairs()).containsExactly(
                org.assertj.core.groups.Tuple.tuple("S00659762", "787932"),
                org.assertj.core.groups.Tuple.tuple("S00592862", "174202"));
    }

    @Test
    void dropsEveryoneWhenTheNextDailyAndCenterRoleAreBothEmpty() {
        timesheet();
        reportedRows.add(OrgReportedDomainHead.create(SNAPSHOT, "S00659762", "787932"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00592862", "174202", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of());

        dhSeats.clear();
        sync.syncFromDaily(CHINA);

        assertThat(dhSeats).isEmpty();
        assertThat(reportedRows).isEmpty();
        verify(positions, never()).save(any());
    }

    @Test
    void doesNotTreatAnExistingMergedSeatAsAFileSeat() {
        timesheet();
        reportedRows.add(OrgReportedDomainHead.create(SNAPSHOT, "S00659762", "787932"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00592862", "174202", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of());

        sync.syncCenter(CHINA);

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        assertThat(reportedPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        verify(seats, never()).findDomainHeadBySnapshot(any());
    }

    @Test
    void keepsOnePersonOnTwoFilePositions() {
        timesheet();
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "174202", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of());

        sync.syncFromDaily(CHINA);

        assertThat(seatPairs()).containsExactly(
                org.assertj.core.groups.Tuple.tuple("S00659762", "787932"),
                org.assertj.core.groups.Tuple.tuple("S00659762", "174202"));
    }

    @Test
    void collapsesDuplicateFileSeatsAndNormalizesTheIdentity() {
        timesheet();
        dhSeats.add(OrgSeat.create(SNAPSHOT, " s00659762 ", " 787932 ", "DOMAIN_HEAD"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "", "787932", "DOMAIN_HEAD"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00000001", "  ", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of());

        sync.syncFromDaily(CHINA);

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        assertThat(reportedPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
    }

    @Test
    void skipsAConfiguredPositionThatHasNoOccupant() {
        timesheet();
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "FINANCE", "POS-GONE", 0),
                CenterDomainHeadAssignee.create(CHINA, "FINANCE", "  ", 0)));
        when(workforce.boundCcgids(CHINA, "POS-GONE")).thenReturn(List.of());

        sync.syncCenter(CHINA);

        assertThat(dhSeats).isEmpty();
        verify(seats).deleteDomainHeadSeats(SNAPSHOT);
        verify(positions, never()).save(any());
    }

    @Test
    void writesASeatWhenCenterRoleStoresACcgid() {
        timesheet();
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "FINANCE", "s00592862", 0)));
        when(workforce.boundCcgids(CHINA, "s00592862")).thenReturn(List.of("s00592862"));

        sync.syncCenter(CHINA);

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00592862", "s00592862"));
    }

    @Test
    void doesNotCreateAPositionNodeThatAlreadyExists() {
        timesheet();
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of());
        when(positions.findById(any())).thenReturn(Optional.of(OrgPosition.create(SNAPSHOT, "787932", "DOMAIN_HEAD")));

        sync.syncFromDaily(CHINA);

        verify(positions, never()).save(any());
        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
    }

    @Test
    void myHrUsesCenterRoleOnly() {
        myHr();
        reportedRows.add(OrgReportedDomainHead.create(SNAPSHOT, "S00659762", "787932"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(INDIA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(INDIA, "FINANCE", "POS-1", 0)));
        when(workforce.boundCcgids(INDIA, "POS-1")).thenReturn(List.of("S00000001"));

        sync.syncCenter(INDIA);

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00000001", "POS-1"));
        assertThat(reportedPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        verify(seats).deleteDomainHeadSeatsForCenter(SNAPSHOT, INDIA);
        verify(seats, never()).deleteDomainHeadSeats(any());
        verify(reported, never()).findBySnapshotId(any());
    }

    @Test
    void syncFromDailyOnMyHrDoesNotRecordTheCurrentSeatsAsFile() {
        myHr();
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(INDIA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(INDIA, "FINANCE", "POS-1", 0)));
        when(workforce.boundCcgids(INDIA, "POS-1")).thenReturn(List.of("S00000001"));

        sync.syncFromDaily(INDIA);

        assertThat(reportedRows).isEmpty();
        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00000001", "POS-1"));
        verify(reported, never()).save(any());
    }

    @Test
    void syncMyHrCentersRewritesEachMyHrCenter() {
        when(centerSources.centersWith(CenterSource.MYHR_SKPI)).thenReturn(Set.of(INDIA));
        myHr();
        when(assignees.findByKeyCenterOrderBySortOrderAsc(INDIA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(INDIA, "FINANCE", "POS-1", 0)));
        when(workforce.boundCcgids(INDIA, "POS-1")).thenReturn(List.of("S00000001"));

        sync.syncMyHrCenters();

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00000001", "POS-1"));
    }

    @Test
    void rebuildDropsTheMyHrOccupantLeftOnTheDailySnapshot() {
        timesheet();
        reportedRows.add(OrgReportedDomainHead.create(SNAPSHOT, "S00659762", "787932"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S0000MYHR", "P100", "DOMAIN_HEAD"));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of(
                CenterDomainHeadAssignee.create(CHINA, "FINANCE", "P100", 0)));
        // Timesheet occupancy: the Supervisor on P100, plus anyone whose Domain Head seat is there.
        when(workforce.boundCcgids(CHINA, "P100")).thenAnswer(invocation -> {
            List<String> people = new ArrayList<>(List.of("S000DAILY"));
            dhSeats.stream()
                    .filter(seat -> "P100".equals(seat.getPositionId()))
                    .forEach(seat -> people.add(seat.getCcgid()));
            return people;
        });

        sync.rebuildAfterSwitch(CHINA);

        assertThat(seatPairs()).containsExactly(
                org.assertj.core.groups.Tuple.tuple("S00659762", "787932"),
                org.assertj.core.groups.Tuple.tuple("S000DAILY", "P100"));
        assertThat(reportedPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
        verify(lthSeats).syncCenter(CHINA);
    }

    @Test
    void doesNothingWhenTheSnapshotOrCenterIsMissing() {
        when(centerSources.sourceMode(CHINA)).thenReturn(CenterSource.TIMESHEET);
        when(snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", CHINA)).thenReturn(Optional.empty());

        sync.syncFromDaily(CHINA);
        sync.syncCenter(CHINA);
        sync.syncFromDaily("  ");
        sync.syncCenter(null);
        sync.rebuildAfterSwitch(CHINA);

        verifyNoInteractions(seats);
        verifyNoInteractions(reported);
    }

    @Test
    void trimsTheCenterBeforeResolvingTheSnapshot() {
        when(centerSources.sourceMode(CHINA)).thenReturn(CenterSource.TIMESHEET);
        when(snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", CHINA)).thenReturn(Optional.of(snapshot));
        when(assignees.findByKeyCenterOrderBySortOrderAsc(CHINA)).thenReturn(List.of());
        dhSeats.add(OrgSeat.create(SNAPSHOT, "S00659762", "787932", "DOMAIN_HEAD"));

        sync.syncFromDaily("  " + CHINA + "  ");

        assertThat(seatPairs()).containsExactly(org.assertj.core.groups.Tuple.tuple("S00659762", "787932"));
    }

    private void timesheet() {
        when(centerSources.sourceMode(CHINA)).thenReturn(CenterSource.TIMESHEET);
        when(snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", CHINA))
                .thenReturn(Optional.of(snapshot));
    }

    private void myHr() {
        when(centerSources.sourceMode(INDIA)).thenReturn(CenterSource.MYHR_SKPI);
        when(snapshots.findByKindAndStatusAndCenter("MYHR", "ACTIVE", ""))
                .thenReturn(Optional.of(snapshot));
    }

    private List<org.assertj.core.groups.Tuple> seatPairs() {
        return dhSeats.stream()
                .map(seat -> org.assertj.core.groups.Tuple.tuple(seat.getCcgid(), seat.getPositionId()))
                .toList();
    }

    private List<org.assertj.core.groups.Tuple> reportedPairs() {
        return reportedRows.stream()
                .map(row -> org.assertj.core.groups.Tuple.tuple(row.getCcgid(), row.getPositionId()))
                .toList();
    }
}
