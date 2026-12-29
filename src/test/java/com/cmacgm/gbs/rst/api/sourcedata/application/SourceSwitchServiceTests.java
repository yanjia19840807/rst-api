package com.cmacgm.gbs.rst.api.sourcedata.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.delegation.persistence.DelegationRepository;
import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadSeatSync;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadAssigneeRepository;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterLthRepository;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchService.Preview;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchService.SectionView;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Person;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.CenterSourceRepository;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.SourceSwitchRepository;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SourceSwitchServiceTests {

    private static final String CENTER = "GBS CHINA";

    @Mock
    private CenterSourceRepository sources;
    @Mock
    private SourceSwitchRepository data;
    @Mock
    private SourceSnapshotRepository snapshots;
    @Mock
    private ProcessInstanceRepository workflows;
    @Mock
    private DelegationRepository delegations;
    @Mock
    private CenterDomainHeadAssigneeRepository domainHeads;
    @Mock
    private CenterLthRepository lths;
    @Mock
    private DomainHeadSeatSync seats;
    @Mock
    private AuditRecorder audits;

    private CenterSource row;
    private SourceSwitchService service;

    @BeforeEach
    void setUp() {
        row = CenterSource.create(CENTER, CenterSource.TIMESHEET);
        row.markPending(CenterSource.MYHR_SKPI);
        row.setPendingOrgReady(true);
        row.setPendingKpiReady(true);
        lenient().when(sources.findById(CENTER)).thenReturn(Optional.of(row));
        lenient().when(sources.save(any())).thenAnswer(call -> call.getArgument(0));
        service = new SourceSwitchService(
                new CenterSourceService(sources), data, snapshots, workflows, delegations,
                domainHeads, lths, seats, audits);
    }

    @Test
    void previewReadsBothSourcesAndKeepsTheCurrentOne() throws Exception {
        UUID daily = active("DAILY", CENTER);
        active("MONTHLY", CENTER);
        active("MYHR", "");
        active("SHARED_KPI", "");
        when(data.people(daily, CENTER)).thenReturn(IntStream.range(0, 250)
                .mapToObj(index -> new Person("C%03d".formatted(index), "Name")).toList());

        Preview preview = service.preview(CENTER);

        SectionView lost = preview.sections().stream()
                .filter(section -> "lostAccess".equals(section.key())).findFirst().orElseThrow();
        assertThat(lost.total()).isEqualTo(250);
        assertThat(lost.rows()).hasSize(SourceSwitchService.PAGE_ROWS);
        assertThat(row.getSourceMode()).isEqualTo(CenterSource.TIMESHEET);
        verify(sources, never()).save(any());
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(service.export(CENTER)))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(preview.sections().size() + 1);
            assertThat(workbook.getSheet("People who lose access").getLastRowNum()).isEqualTo(250);
        }
    }

    @Test
    void confirmSwitchesAndRebuildsSeats() {
        active("MYHR", "");
        active("SHARED_KPI", "");
        String token = service.preview(CENTER).token();

        service.confirm(CENTER, token, "ADMIN1");

        assertThat(row.getSourceMode()).isEqualTo(CenterSource.MYHR_SKPI);
        assertThat(row.getPendingSourceMode()).isNull();
        verify(seats).rebuildAfterSwitch(CENTER);
        verify(audits).recordCurrent(
                AuditObject.centerSource(CENTER),
                AuditAction.UPDATE,
                AuditDetail.builder()
                        .change("Source", "Timesheet", "MyHR + SKPI")
                        .note("Switch confirmed.")
                        .build());
    }

    @Test
    void schedulingASwitchIsRecordedOnceAndSavingTheSameChoiceIsNot() {
        CenterSource fresh = CenterSource.create(CENTER, CenterSource.TIMESHEET);
        when(sources.findById(CENTER)).thenReturn(Optional.of(fresh));

        service.schedule(CENTER, CenterSource.MYHR_SKPI);
        service.schedule(CENTER, CenterSource.MYHR_SKPI);

        verify(audits).recordCurrent(
                AuditObject.centerSource(CENTER),
                AuditAction.UPDATE,
                AuditDetail.builder().change("Pending source", null, "MyHR + SKPI").build());
    }

    @Test
    void confirmRejectsAPreviewOfOlderFiles() {
        active("MYHR", "");
        active("SHARED_KPI", "");
        String token = service.preview(CENTER).token();
        active("SHARED_KPI", "");

        assertThatThrownBy(() -> service.confirm(CENTER, token, "ADMIN1"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("New data was imported after this preview.");
        assertThat(row.getSourceMode()).isEqualTo(CenterSource.TIMESHEET);
        verify(seats, never()).rebuildAfterSwitch(any());
    }

    @Test
    void previewNeedsBothFiles() {
        row.setPendingKpiReady(false);

        assertThatThrownBy(() -> service.preview(CENTER))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Both files of the new source must sync first.");
    }

    private UUID active(String kind, String scope) {
        UUID id = UUID.randomUUID();
        SourceSnapshot snapshot = mock(SourceSnapshot.class);
        lenient().when(snapshot.getId()).thenReturn(id);
        lenient().when(snapshot.getKind()).thenReturn(kind);
        lenient().when(snapshots.findByKindAndStatusAndCenter(kind, "ACTIVE", scope))
                .thenReturn(Optional.of(snapshot));
        return id;
    }
}
