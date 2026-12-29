package com.cmacgm.gbs.rst.api.sourcedata.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.country.CountryMap;
import com.cmacgm.gbs.rst.api.country.CountryStandards;
import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadSeatSync;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.cmacgm.gbs.rst.api.sourcedata.application.MyHrWorkbookParser.PersonRow;
import com.cmacgm.gbs.rst.api.sourcedata.application.MyHrWorkbookParser.PositionRow;
import com.cmacgm.gbs.rst.api.sourcedata.application.SharedKpiWorkbookParser.KpiRow;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.CenterDeliveryHcRepository;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.CenterSourceRepository;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.GbsSiteCodeRepository;
import com.cmacgm.gbs.rst.api.timesheet.application.GbsProcessCatalogSource;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSourceResolver;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPersonRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionParentRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgSeatRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.ProcessScopeRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceIssueRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

class SourceDataImportServiceTests {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"), ZoneOffset.UTC);

    private final Map<String, CenterSource> centerRows = new LinkedHashMap<>();
    private final Map<UUID, SourceSnapshot> runs = new LinkedHashMap<>();
    private final List<OrgPosition> storedPositions = new ArrayList<>();

    private final MyHrWorkbookParser myHrParser = mock(MyHrWorkbookParser.class);
    private final SharedKpiWorkbookParser skpiParser = mock(SharedKpiWorkbookParser.class);
    private final SharedKpiCalculator skpiCalculator = mock(SharedKpiCalculator.class);
    private final SourceSnapshotRepository snapshots = mock(SourceSnapshotRepository.class);
    private final OrgPositionRepository positions = mock(OrgPositionRepository.class);
    private final DomainHeadSeatSync domainHeadSeats = mock(DomainHeadSeatSync.class);
    private final MicrosoftGraphService graph = mock(MicrosoftGraphService.class);
    private CenterSourceService centers;
    private SourceDataImportService service;

    @BeforeEach
    void setUp() {
        CenterSourceRepository centerRepository = mock(CenterSourceRepository.class);
        when(centerRepository.findAll()).thenAnswer(invocation -> new ArrayList<>(centerRows.values()));
        when(centerRepository.findById(any())).thenAnswer(invocation ->
                Optional.ofNullable(centerRows.get(invocation.<String>getArgument(0))));
        when(centerRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        centers = new CenterSourceService(centerRepository);
        centerRows.put("GBS INDIA", CenterSource.create("GBS INDIA", CenterSource.MYHR_SKPI));
        centerRows.put("GBS CHINA", CenterSource.create("GBS CHINA", CenterSource.TIMESHEET));

        when(snapshots.saveAndFlush(any())).thenAnswer(invocation -> {
            SourceSnapshot run = invocation.getArgument(0);
            runs.put(run.getId(), run);
            return run;
        });
        when(snapshots.findById(any())).thenAnswer(invocation ->
                Optional.ofNullable(runs.get(invocation.<UUID>getArgument(0))));
        when(snapshots.lockById(any())).thenAnswer(invocation ->
                Optional.ofNullable(runs.get(invocation.<UUID>getArgument(0))));
        when(positions.saveAll(any())).thenAnswer(invocation -> {
            invocation.<Iterable<OrgPosition>>getArgument(0).forEach(storedPositions::add);
            return List.of();
        });

        TimesheetSourceResolver sources = mock(TimesheetSourceResolver.class);
        when(sources.storeManualModule(any(), any(), any())).thenReturn(new TimesheetSourceResolver.Source(
                "upload.xlsx", InputStream.nullInputStream(), "drive-1", "etag-1", "MANUAL", null));
        CountryStandards countries = mock(CountryStandards.class);
        when(countries.load()).thenReturn(CountryMap.keepingRaw());

        when(myHrParser.parse(any())).thenReturn(new MyHrWorkbookParser.Parsed(
                List.of(
                        person(2, "I1", "IND-India", "IND-A1", "0"),
                        person(3, "I2", "IND-India", "IND-SUP", "2"),
                        person(4, "C1", "CHN-China", "CHN-A1", "0")),
                List.of(
                        new PositionRow(2, "IND-A1", "A", "IND-SUP", "India"),
                        new PositionRow(3, "IND-VACANT", "A", "IND-SUP", "India"),
                        new PositionRow(4, "IND-SUP", "A", null, "India"),
                        new PositionRow(5, "CHN-A1", "A", null, "China"))));
        when(skpiParser.parse(any())).thenReturn(List.of(new KpiRow(
                2, "202611", "CMA CGM", "CHENNAI-1", "Finance", "Standard Bookings", "CHINA", "1")));
        when(skpiCalculator.compute(any(), any(), any(), any(), any(), any())).thenReturn(
                new SharedKpiCalculator.Result("202611", List.of(), List.of(), new ArrayList<>(), true));

        service = new SourceDataImportService(
                myHrParser,
                skpiParser,
                new MyHrOrgCalculator(),
                skpiCalculator,
                centers,
                mock(GbsSiteCodeRepository.class),
                mock(GbsProcessCatalogSource.class),
                snapshots,
                mock(SourceIssueRepository.class),
                mock(OrgPersonRepository.class),
                positions,
                mock(OrgPositionParentRepository.class),
                mock(OrgSeatRepository.class),
                mock(ProcessScopeRepository.class),
                mock(CenterDeliveryHcRepository.class),
                mock(PlatformTransactionManager.class),
                CLOCK,
                mock(AuditRecorder.class, RETURNS_DEEP_STUBS),
                sources,
                countries,
                domainHeadSeats,
                graph);
    }

    @Test
    void aReplacedImportIsNotActivated() {
        when(myHrParser.parse(any())).thenReturn(new MyHrWorkbookParser.Parsed(
                List.of(person(2, "I1", "IND-India", "IND-A1", "0")),
                List.of(new PositionRow(2, "IND-A1", "A", null, "India"))));
        // Another upload replaces this one just before it is activated.
        when(snapshots.lockById(any())).thenAnswer(invocation -> {
            SourceSnapshot run = runs.get(invocation.<UUID>getArgument(0));
            run.markFailed("SUPERSEDED", "Replaced by a newer sync.", CLOCK.instant());
            return Optional.of(run);
        });

        assertThatThrownBy(() -> service.importMyHr("MyHR.xlsx", new byte[] {1}))
                .isInstanceOf(ApiException.class)
                .hasMessage("Replaced by a newer sync.");

        assertThat(storedPositions).isEmpty();
        assertThat(runs.values()).singleElement()
                .matches(run -> "FAILED".equals(run.getStatus()) && "SUPERSEDED".equals(run.getErrorCode()));
        verify(snapshots, never()).archiveOtherActive(any(), any(), any(), any());
    }

    @Test
    void myHrRebuildsCurrentAndPendingCentersWithTheirVacantPositions() {
        centers.update("GBS CHINA", CenterSource.MYHR_SKPI);
        SourceSnapshot active = SourceSnapshot.startLoading(
                "MYHR", LocalDate.of(2026, 12, 1), (short) 1, CLOCK.instant());
        active.setSource("drive-1", "etag-1", "MANUAL", "MyHR.xlsx");
        when(snapshots.findByKindAndStatusAndCenter("MYHR", "ACTIVE", "")).thenReturn(Optional.of(active));
        when(graph.getDriveItemBytesById("drive-1")).thenReturn(new byte[] {1});

        service.recomputeActive("MYHR");

        assertThat(storedPositions)
                .extracting(OrgPosition::getPositionId, OrgPosition::getRoleType, OrgPosition::getCenter)
                .containsExactlyInAnyOrder(
                        tuple("IND-A1", "AGENT", "GBS INDIA"),
                        tuple("IND-VACANT", "AGENT", "GBS INDIA"),
                        tuple("IND-SUP", "SUPERVISOR", "GBS INDIA"),
                        tuple("CHN-A1", "AGENT", "GBS CHINA"));
        assertThat(centers.sourceMode("GBS CHINA")).isEqualTo(CenterSource.TIMESHEET);
    }

    @Test
    void uploadingBothFilesOnlyMakesThePendingSwitchReady() {
        centers.update("GBS CHINA", CenterSource.MYHR_SKPI);

        service.importMyHr("MyHR.xlsx", new byte[] {1});
        assertThat(centerRows.get("GBS CHINA").readyToSwitch()).isFalse();

        service.importSharedKpi("SKPI.xlsx", new byte[] {1});

        verify(skpiCalculator).compute(
                any(), any(), any(), eq(Set.of("GBS INDIA", "GBS CHINA")), any(), any());
        assertThat(centerRows.get("GBS CHINA").readyToSwitch()).isTrue();
        assertThat(centers.sourceMode("GBS CHINA")).isEqualTo(CenterSource.TIMESHEET);
        verify(domainHeadSeats, never()).syncCenter("GBS CHINA");
    }

    @Test
    void timesheetCenterWithoutAPendingSwitchIsLeftOut() {
        service.importMyHr("MyHR.xlsx", new byte[] {1});

        assertThat(storedPositions).extracting(OrgPosition::getCenter).containsOnly("GBS INDIA");
        assertThat(centers.sourceMode("GBS CHINA")).isEqualTo(CenterSource.TIMESHEET);
    }

    @Test
    void syncNeedsAtLeastOneMyHrCenter() {
        centerRows.remove("GBS INDIA");

        assertThatThrownBy(() -> service.startSharePointSync(List.of("MYHR")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("No center uses MyHR + SKPI");
        assertThat(service.sharePointSyncStatus().running()).isFalse();
    }

    private static PersonRow person(
            int row, String ccgid, String country, String position, String directReports) {
        return new PersonRow(
                row, "P" + row, ccgid, "Active", "Last", "First", ccgid + "@example.com",
                directReports, country, "Agent", position, LocalDate.of(2026, 12, 1));
    }
}
