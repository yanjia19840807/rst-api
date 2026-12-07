package com.cmacgm.gbs.rst.api.domainhead.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.domainhead.domain.CenterDomainHeadAssignee;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadAssigneeRepository;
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
class DomainHeadSeatSyncTests {

    private static final UUID SNAPSHOT = UUID.fromString("00000000-0000-0000-0000-000000000001");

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
    private SourceSnapshot snapshot;

    private DomainHeadSeatSync sync;

    @BeforeEach
    void setUp() {
        sync = new DomainHeadSeatSync(assignees, workforce, centerSources, snapshots, seats, positions);
    }

    @Test
    void writesOneSeatPerOccupantAndSharesAPositionAcrossDomains() {
        when(centerSources.sourceMode("GBS CHINA")).thenReturn(CenterSource.TIMESHEET);
        when(snapshot.getId()).thenReturn(SNAPSHOT);
        when(snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", "GBS CHINA"))
                .thenReturn(Optional.of(snapshot));
        when(assignees.findByKeyCenterOrderBySortOrderAsc("GBS CHINA")).thenReturn(List.of(
                CenterDomainHeadAssignee.create("GBS CHINA", "CUSTOMER CARE", "POS-1", 0),
                CenterDomainHeadAssignee.create("GBS CHINA", "FINANCE", "POS-1", 0)));
        when(workforce.boundCcgids("GBS CHINA", "POS-1")).thenReturn(List.of("S00000002", "S00000001"));
        when(positions.findById(any())).thenReturn(Optional.empty());

        sync.syncCenter("GBS CHINA");

        verify(seats).deleteDomainHeadSeatsForCenter(SNAPSHOT, "GBS CHINA");
        ArgumentCaptor<OrgSeat> saved = ArgumentCaptor.forClass(OrgSeat.class);
        verify(seats, org.mockito.Mockito.times(2)).save(saved.capture());
        assertThat(saved.getAllValues())
                .extracting(OrgSeat::getCcgid, OrgSeat::getPositionId, OrgSeat::getRoleType)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("S00000002", "POS-1", "DOMAIN_HEAD"),
                        org.assertj.core.groups.Tuple.tuple("S00000001", "POS-1", "DOMAIN_HEAD"));
        ArgumentCaptor<OrgPosition> node = ArgumentCaptor.forClass(OrgPosition.class);
        verify(positions).save(node.capture());
        assertThat(node.getValue().getPositionId()).isEqualTo("POS-1");
        assertThat(node.getValue().getRoleType()).isEqualTo("DOMAIN_HEAD");
    }

    @Test
    void skipsAKeyThatIsNotInTheCenter() {
        when(centerSources.sourceMode("GBS CHINA")).thenReturn(CenterSource.TIMESHEET);
        when(snapshot.getId()).thenReturn(SNAPSHOT);
        when(snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", "GBS CHINA"))
                .thenReturn(Optional.of(snapshot));
        when(assignees.findByKeyCenterOrderBySortOrderAsc("GBS CHINA")).thenReturn(List.of(
                CenterDomainHeadAssignee.create("GBS CHINA", "FINANCE", "POS-GONE", 0)));
        when(workforce.boundCcgids("GBS CHINA", "POS-GONE")).thenReturn(List.of());

        sync.syncCenter("GBS CHINA");

        verify(seats).deleteDomainHeadSeatsForCenter(SNAPSHOT, "GBS CHINA");
        verify(seats, never()).save(any());
        verify(positions, never()).save(any());
    }
}
