package com.cmacgm.gbs.rst.api.domainhead.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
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
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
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
    private CenterLthRepository lthRows;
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
    private SourceSnapshot snapshot;

    private LthSeatSync sync;

    @BeforeEach
    void setUp() {
        sync = new LthSeatSync(lthRows, workforce, centerSources, snapshots, seats, positions);
    }

    @Test
    void writesOneSeatForTheConfiguredPosition() {
        when(lthRows.findById("GBS PHILIPPINES"))
                .thenReturn(Optional.of(CenterLth.create("GBS PHILIPPINES", "439995")));
        when(centerSources.sourceMode("GBS PHILIPPINES")).thenReturn(CenterSource.MYHR_SKPI);
        when(snapshot.getId()).thenReturn(SNAPSHOT);
        when(snapshots.findByKindAndStatusAndCenter("MYHR", "ACTIVE", "")).thenReturn(Optional.of(snapshot));
        when(workforce.boundCcgids("GBS PHILIPPINES", "439995")).thenReturn(List.of("S10049760"));
        when(positions.findById(any())).thenReturn(Optional.empty());

        sync.syncCenter("GBS PHILIPPINES");

        verify(seats).deleteLthSeatsForCenter(SNAPSHOT, "GBS PHILIPPINES", "439995");
        verify(positions).flush();
        ArgumentCaptor<OrgSeat> saved = ArgumentCaptor.forClass(OrgSeat.class);
        verify(seats).save(saved.capture());
        assertThat(saved.getValue().getCcgid()).isEqualTo("S10049760");
        assertThat(saved.getValue().getPositionId()).isEqualTo("439995");
        assertThat(saved.getValue().getRoleType()).isEqualTo(RstRoles.LOCAL_TRANSFORMATION_HEAD);
        ArgumentCaptor<OrgPosition> node = ArgumentCaptor.forClass(OrgPosition.class);
        verify(positions).save(node.capture());
        assertThat(node.getValue().getPositionId()).isEqualTo("439995");
    }

    @Test
    void removesTheSeatWhenTheConfigurationIsCleared() {
        CenterLth cleared = CenterLth.create("GBS CHINA", "701043");
        cleared.clear();
        when(lthRows.findById("GBS CHINA")).thenReturn(Optional.of(cleared));
        when(centerSources.sourceMode("GBS CHINA")).thenReturn(CenterSource.TIMESHEET);
        when(snapshot.getId()).thenReturn(SNAPSHOT);
        when(snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", "GBS CHINA"))
                .thenReturn(Optional.of(snapshot));

        sync.syncCenter(" GBS CHINA ");

        verify(seats).deleteLthSeatsForCenter(SNAPSHOT, "GBS CHINA", "");
        verify(seats, never()).save(any());
        verify(positions, never()).save(any());
    }

    @Test
    void doesNothingWhenTheSnapshotIsMissing() {
        when(centerSources.sourceMode("GBS CHINA")).thenReturn(CenterSource.TIMESHEET);
        when(snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", "GBS CHINA")).thenReturn(Optional.empty());

        sync.syncCenter("GBS CHINA");

        verify(seats, never()).deleteLthSeatsForCenter(any(), any(), any());
        verify(seats, never()).save(any());
    }
}
