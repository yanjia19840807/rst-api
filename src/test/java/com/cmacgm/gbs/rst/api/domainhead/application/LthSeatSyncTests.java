package com.cmacgm.gbs.rst.api.domainhead.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.domainhead.domain.CenterLth;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterLthRepository;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgSeatRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LthSeatSyncTests {

    private static final UUID SNAPSHOT = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    @Mock
    private DomainHeadConfigService domainHeads;
    @Mock
    private CenterLthRepository lthRows;
    @Mock
    private CenterSourceService centerSources;
    @Mock
    private SourceSnapshotRepository snapshots;
    @Mock
    private OrgSeatRepository seats;
    @Mock
    private OrgPositionRepository positions;
    @Mock
    private SourceSnapshot snapshot;

    private LthSeatSync sync;

    @BeforeEach
    void setUp() {
        sync = new LthSeatSync(domainHeads, lthRows, centerSources, snapshots, seats, positions);
    }

    @Test
    void writesOneSeatForTheCenterPosition() {
        CenterLth china = CenterLth.create("GBS CHINA", "S00683842");
        when(domainHeads.assignedLthKeysFor("S00683842")).thenReturn(Set.of("S00683842"));
        when(lthRows.findAll()).thenReturn(List.of(china, CenterLth.create("GBS INDIA", "271594")));
        when(centerSources.sourceMode("GBS CHINA")).thenReturn(CenterSource.TIMESHEET);
        when(snapshot.getId()).thenReturn(SNAPSHOT);
        when(snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", "GBS CHINA"))
                .thenReturn(Optional.of(snapshot));
        when(seats.findLthSeatsForCenter(SNAPSHOT, "GBS CHINA", "S00683842")).thenReturn(List.of());
        when(positions.findById(any())).thenReturn(Optional.empty());

        sync.syncOnLogin("S00683842");

        verify(seats).deleteLthSeatsForCenter(SNAPSHOT, "GBS CHINA", "S00683842");
        ArgumentCaptor<OrgSeat> saved = ArgumentCaptor.forClass(OrgSeat.class);
        verify(seats).save(saved.capture());
        assertThat(saved.getValue().getCcgid()).isEqualTo("S00683842");
        assertThat(saved.getValue().getPositionId()).isEqualTo("S00683842");
        assertThat(saved.getValue().getRoleType()).isEqualTo(RstRoles.LOCAL_TRANSFORMATION_HEAD);
        ArgumentCaptor<OrgPosition> node = ArgumentCaptor.forClass(OrgPosition.class);
        verify(positions).save(node.capture());
        assertThat(node.getValue().getPositionId()).isEqualTo("S00683842");
        assertThat(node.getValue().getRoleType()).isEqualTo(RstRoles.LOCAL_TRANSFORMATION_HEAD);
    }

    @Test
    void leavesTheExistingRowWhenItIsAlreadyThatPerson() {
        when(domainHeads.assignedLthKeysFor("S00683842")).thenReturn(Set.of("S00683842"));
        when(lthRows.findAll()).thenReturn(List.of(CenterLth.create("GBS CHINA", "S00683842")));
        when(centerSources.sourceMode("GBS CHINA")).thenReturn(CenterSource.TIMESHEET);
        when(snapshot.getId()).thenReturn(SNAPSHOT);
        when(snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", "GBS CHINA"))
                .thenReturn(Optional.of(snapshot));
        when(seats.findLthSeatsForCenter(SNAPSHOT, "GBS CHINA", "S00683842")).thenReturn(List.of(
                OrgSeat.create(SNAPSHOT, "S00683842", "S00683842", RstRoles.LOCAL_TRANSFORMATION_HEAD)));

        sync.syncOnLogin(" s00683842 ");

        verify(seats, never()).deleteLthSeatsForCenter(any(), any(), any());
        verify(seats, never()).save(any());
    }

    @Test
    void doesNothingWhenThePersonIsNotTheConfiguredLth() {
        when(domainHeads.assignedLthKeysFor("S01304979")).thenReturn(Set.of());

        sync.syncOnLogin("S01304979");

        verify(lthRows, never()).findAll();
        verify(seats, never()).save(any());
        verify(domainHeads, never()).claimLthForLogin(any());
    }

    @Test
    void ssoLoginClaimsThePersonsCenterThenWritesThatSeat() {
        when(domainHeads.claimLthForLogin("S10049760"))
                .thenReturn(Optional.of(new DomainHeadConfigService.ClaimedLth("GBS PHILIPPINES", "439995")));
        when(centerSources.sourceMode("GBS PHILIPPINES")).thenReturn(CenterSource.MYHR_SKPI);
        when(snapshot.getId()).thenReturn(SNAPSHOT);
        when(snapshots.findByKindAndStatusAndCenter("MYHR", "ACTIVE", ""))
                .thenReturn(Optional.of(snapshot));
        when(seats.findLthSeatsForCenter(SNAPSHOT, "GBS PHILIPPINES", "439995")).thenReturn(List.of());
        when(positions.findById(any())).thenReturn(Optional.empty());

        sync.syncOnLogin("S10049760", true);

        verify(seats).deleteLthSeatsForCenter(SNAPSHOT, "GBS PHILIPPINES", "439995");
        ArgumentCaptor<OrgSeat> saved = ArgumentCaptor.forClass(OrgSeat.class);
        verify(seats).save(saved.capture());
        assertThat(saved.getValue().getCcgid()).isEqualTo("S10049760");
        assertThat(saved.getValue().getPositionId()).isEqualTo("439995");
        assertThat(saved.getValue().getRoleType()).isEqualTo(RstRoles.LOCAL_TRANSFORMATION_HEAD);
        verify(domainHeads, never()).assignedLthKeysFor(any());
    }
}
