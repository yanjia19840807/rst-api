package com.cmacgm.gbs.rst.api.timesheet.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.cmacgm.gbs.rst.api.country.CountryMap;
import com.cmacgm.gbs.rst.api.country.SharePointCountryStandards;
import com.cmacgm.gbs.rst.api.timesheet.application.GbsProcessCatalog;
import com.cmacgm.gbs.rst.api.timesheet.application.GbsProcessCatalogSource;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSourceResolver;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncService;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** A new sync takes over from an unfinished one, on a real database. */
@SpringBootTest
@ActiveProfiles("test")
class ReplacedSyncIntegrationTests {

    private static final Instant NOW = Instant.parse("2026-12-29T00:00:00Z");
    private static final String CENTER = "GBS INDIA";

    @Autowired
    private SourceSnapshotRepository snapshots;

    @Autowired
    private TimesheetSyncService sync;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private TimesheetSourceResolver sources;

    @MockitoBean
    private GbsProcessCatalogSource catalogs;

    @MockitoBean
    private SharePointCountryStandards countries;

    private final List<UUID> created = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (UUID id : created) {
            for (String table : List.of(
                    "source_issue", "supervisor_delivery_hc", "supervisor_process", "process_scope")) {
                jdbc.update("delete from " + table + " where source_snapshot_id = ?", id);
            }
            jdbc.update("update source_snapshot set latest_audit_event_id = null where id = ?", id);
            jdbc.update("delete from audit_event where entity_id = ?", id);
            jdbc.update("delete from source_snapshot where id = ?", id);
        }
    }

    @Test
    void anUploadClosesTheSyncLeftBehindByARestart() throws Exception {
        UUID left = loading("MONTHLY", CENTER, null, 90);
        byte[] csv;
        try (InputStream in = getClass().getResourceAsStream("/timesheet/monthly-sample.csv")) {
            csv = in.readAllBytes();
        }
        when(catalogs.load()).thenReturn(GbsProcessCatalog.allowing("PL3"));
        when(countries.load()).thenReturn(CountryMap.keepingRaw());
        when(sources.storeManual(any(), any())).thenReturn(new TimesheetSourceResolver.Source(
                "Monthly Report of 202606(GBS INDIA).csv", new ByteArrayInputStream(csv),
                "drive-replaced", "etag-replaced", "MANUAL", LocalDate.of(2026, 6, 30)));

        TimesheetSyncService.SyncResult result = sync.syncUploaded("Monthly Report of 202606(GBS INDIA).csv", csv);
        created.add(result.id());

        assertThat(result.status()).isEqualTo("ACTIVE");
        SourceSnapshot closed = snapshots.findById(left).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo("FAILED");
        assertThat(closed.getErrorMessage()).isEqualTo("Replaced by a newer sync.");
        assertThat(jdbc.queryForObject(
                "select count(*) from supervisor_delivery_hc where source_snapshot_id = ?", Integer.class, result.id()))
                .isEqualTo(2);
    }

    @Test
    void onlyTheSameSourceIsReplaced() {
        UUID same = loading("SHARED_KPI", "", "202611", 91);
        UUID otherPeriod = loading("SHARED_KPI", "", "202610", 92);
        UUID otherKind = loading("MYHR", "", null, 93);

        assertThat(replace("SHARED_KPI", "", "202611", UUID.randomUUID())).isEqualTo(1);
        assertThat(status(same)).isEqualTo("FAILED");
        assertThat(status(otherPeriod)).isEqualTo("LOADING");

        assertThat(replace("MYHR", "", "", UUID.randomUUID())).isEqualTo(1);
        assertThat(status(otherKind)).isEqualTo("FAILED");
        assertThat(status(otherPeriod)).isEqualTo("LOADING");
    }

    @Test
    void aSyncThatIsAlreadyActivatingFinishesFirst() throws Exception {
        UUID running = loading("DAILY", CENTER, null, 94);
        CountDownLatch locked = new CountDownLatch(1);
        CompletableFuture<Void> activating = CompletableFuture.runAsync(() ->
                new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    SourceSnapshot run = snapshots.lockById(running).orElseThrow();
                    locked.countDown();
                    pause();
                    run.markKept(1, "hash", NOW);
                    snapshots.saveAndFlush(run);
                }));
        assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(replace("DAILY", CENTER, "", UUID.randomUUID())).isZero();
        activating.get(5, TimeUnit.SECONDS);
        assertThat(status(running)).isEqualTo("ARCHIVED");
    }

    private int replace(String kind, String center, String period, UUID keep) {
        return new TransactionTemplate(transactions).execute(status -> snapshots.failOtherLoading(
                kind, center, period, keep, "SUPERSEDED", "Replaced by a newer sync.", NOW));
    }

    private String status(UUID id) {
        return snapshots.findById(id).orElseThrow().getStatus();
    }

    private UUID loading(String kind, String center, String period, int attempt) {
        SourceSnapshot run = SourceSnapshot.startLoading(kind, LocalDate.of(2026, 5, 31), (short) attempt, NOW);
        run.setCenter(center);
        run.setPeriod(period);
        snapshots.saveAndFlush(run);
        created.add(run.getId());
        return run.getId();
    }

    private static void pause() {
        try {
            Thread.sleep(300);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
