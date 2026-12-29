package com.cmacgm.gbs.rst.api.timesheet.application;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadSeatSync;
import com.cmacgm.gbs.rst.api.country.CountryMap;
import com.cmacgm.gbs.rst.api.country.CountryStandards;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReportParser.ReportRow;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSourceResolver.Source;
import com.cmacgm.gbs.rst.api.timesheet.domain.TimesheetSyncErrorCode;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceIssue;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SupervisorDeliveryHcRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgSeatRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPersonRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionParentRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.ProcessScopeRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SupervisorProcessRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceIssueRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;

/**
 * One pipeline for Daily and Monthly Timesheet sync.
 */
@Service
public class TimesheetSyncService {

    private static final Logger log = LoggerFactory.getLogger(TimesheetSyncService.class);

    private final TimesheetReportParser parser;
    private final TimesheetDailyCalculator dailyCalculator;
    private final TimesheetMonthlyCalculator monthlyCalculator;
    private final CountryStandards countries;
    private final TimesheetSourceResolver sources;
    private final GbsProcessCatalogSource processCatalogs;
    private final SourceSnapshotRepository syncRuns;
    private final OrgPersonRepository people;
    private final OrgPositionRepository positions;
    private final OrgPositionParentRepository parents;
    private final OrgSeatRepository seats;
    private final SupervisorProcessRepository scopes;
    private final ProcessScopeRepository processes;
    private final SupervisorDeliveryHcRepository kpis;
    private final SourceIssueRepository issues;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final TimesheetSyncAlertNotifier alertNotifier;
    private final AuditRecorder audits;
    private final DomainHeadSeatSync domainHeadSeats;

    /**
     * @param parser report parser
     * @param dailyCalculator Daily compute
     * @param monthlyCalculator Monthly compute
     * @param countries REF Customer Country and Country Mapping
     * @param sources SharePoint source
     * @param processCatalogs GBS Process catalog
     * @param syncRuns run repository
     * @param people person repository
     * @param positions position repository
     * @param parents parent-edge repository
     * @param seats occupancy repository
     * @param scopes supervisor-process repository
     * @param processes process repository
     * @param kpis KPI repository
     * @param issues issue repository
     * @param transactionManager cutover transactions
     * @param clock timestamps
     * @param alertNotifier failure email
     * @param audits sync-run audit
     * @param domainHeadSeats Center Role Domain Head seats; null skips that rewrite
     */
    public TimesheetSyncService(
            TimesheetReportParser parser,
            TimesheetDailyCalculator dailyCalculator,
            TimesheetMonthlyCalculator monthlyCalculator,
            CountryStandards countries,
            TimesheetSourceResolver sources,
            GbsProcessCatalogSource processCatalogs,
            SourceSnapshotRepository syncRuns,
            OrgPersonRepository people,
            OrgPositionRepository positions,
            OrgPositionParentRepository parents,
            OrgSeatRepository seats,
            SupervisorProcessRepository scopes,
            ProcessScopeRepository processes,
            SupervisorDeliveryHcRepository kpis,
            SourceIssueRepository issues,
            PlatformTransactionManager transactionManager,
            Clock clock,
            TimesheetSyncAlertNotifier alertNotifier,
            AuditRecorder audits,
            DomainHeadSeatSync domainHeadSeats) {
        this.parser = parser;
        this.dailyCalculator = dailyCalculator;
        this.monthlyCalculator = monthlyCalculator;
        this.countries = countries;
        this.sources = sources;
        this.processCatalogs = processCatalogs;
        this.syncRuns = syncRuns;
        this.people = people;
        this.positions = positions;
        this.parents = parents;
        this.seats = seats;
        this.scopes = scopes;
        this.processes = processes;
        this.kpis = kpis;
        this.issues = issues;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.alertNotifier = alertNotifier;
        this.audits = audits;
        this.domainHeadSeats = domainHeadSeats;
    }

    /**
     * Syncs both kinds, every Center found in SharePoint.
     *
     * @return daily then monthly results
     */
    public List<SyncResult> syncAll() {
        List<SyncResult> results = new ArrayList<>();
        results.addAll(sync("DAILY"));
        results.addAll(sync("MONTHLY"));
        return results;
    }

    /**
     * Syncs one kind from SharePoint. Each Center file is a separate snapshot.
     *
     * @param kind DAILY or MONTHLY
     * @return one result per Center
     */
    public List<SyncResult> sync(String kind) {
        return syncFromSharePoint(kind);
    }

    /**
     * Uploads to Manual/Timesheet then parses. The file is stored even when parse fails.
     * Who clicked is recorded on the sync audit event.
     *
     * @param fileName original name
     * @param content file bytes
     * @return result
     */
    public SyncResult syncUploaded(String fileName, byte[] content) {
        Source source = sources.storeManual(fileName, content == null ? new byte[0] : content);
        String kind = TimesheetReportName.parse(source.fileName())
                .map(TimesheetReportName.Parsed::kind)
                .orElseGet(() -> guessKind(source.fileName()));
        return syncFromSource(kind, source);
    }

    /**
     * Syncs every Center file of one kind from SharePoint.
     * A scheduled run has no login, so the audit actor is {@code SYSTEM}.
     * Unchanged etag or content keeps the ACTIVE snapshot.
     *
     * @param kind DAILY or MONTHLY
     * @return one result per Center
     */
    public List<SyncResult> syncFromSharePoint(String kind) {
        return syncFromSharePoint(kind, false);
    }

    /**
     * Syncs every Center file of one kind from SharePoint.
     * {@code recompute} is the admin button: the newest file is parsed and activated
     * even when its etag, content hash, or filename date match an older ACTIVE snapshot.
     * Scheduled runs pass {@code false} and keep those short-circuits. Only a scheduled
     * failure sends mail.
     *
     * @param kind DAILY or MONTHLY
     * @param recompute whether an admin asked to rebuild the current files
     * @return one result per Center
     */
    public List<SyncResult> syncFromSharePoint(String kind, boolean recompute) {
        return syncFromSharePoint(kind, recompute, null);
    }

    /**
     * Syncs one kind from SharePoint. A non-null center set opens only those
     * Center files. One Center's failure does not roll back the others.
     *
     * @param kind DAILY or MONTHLY
     * @param recompute whether an admin asked to rebuild the current files
     * @param centers centers to sync, or null for every file in the folder
     * @return one result per synced Center
     */
    public List<SyncResult> syncFromSharePoint(String kind, boolean recompute, Set<String> centers) {
        if (centers != null && centers.isEmpty()) {
            return List.of();
        }
        String normalized = normalizeKind(kind);
        boolean alert = !recompute;
        List<Source> files;
        try {
            files = sources.openAll(normalized);
        } catch (ApiException ex) {
            failWithoutRows(
                    normalized,
                    new Source(null, InputStream.nullInputStream(), null, null, "SHAREPOINT", null),
                    ex.code(),
                    ex.getMessage(),
                    alert);
            throw ex;
        }
        CountryMap countryMap = null;
        if ("MONTHLY".equals(normalized)) {
            try {
                countryMap = countries.load();
            } catch (ApiException ex) {
                failWithoutRows(
                        normalized,
                        new Source(null, InputStream.nullInputStream(), null, null, "SHAREPOINT", null),
                        ex.code(),
                        ex.getMessage(),
                        alert);
                throw ex;
            }
        }
        List<SyncResult> results = new ArrayList<>();
        for (Source source : files) {
            String center = resolveCenter(source);
            if (centers != null && !centers.contains(center)) {
                continue;
            }
            try {
                results.add(syncFromSource(normalized, source, recompute, alert, countryMap));
            } catch (RuntimeException ex) {
                if (centers == null) {
                    throw ex;
                }
                log.error("Timesheet {} {} failed: {}", normalized, center, ex.getMessage(), ex);
            }
        }
        return results;
    }

    private SyncResult syncFromSource(String kind, Source source) {
        return syncFromSource(kind, source, false, false, null);
    }

    private SyncResult syncFromSource(
            String kind, Source source, boolean recompute, boolean alert, CountryMap countryMap) {
        String center = resolveCenter(source);
        var active = syncRuns.findByKindAndStatusAndCenter(kind, "ACTIVE", center);
        if (!recompute
                && !isManual(source)
                && source.filenameDate() != null
                && active.isPresent()
                && source.filenameDate().isBefore(active.get().getSyncDate())) {
            log.info("Timesheet {} {} stale file skipped: {}", kind, center, source.fileName());
            return toResult(active.get());
        }
        if (!recompute
                && !isManual(source)
                && source.filenameDate() != null
                && active.isPresent()
                && source.filenameDate().equals(active.get().getSyncDate())
                && source.driveItemId() != null
                && source.etag() != null) {
            var same = syncRuns.findByKindAndStatusAndSourceDriveItemIdAndSourceEtag(
                    kind, "ACTIVE", source.driveItemId(), source.etag());
            if (same.isPresent() && center.equals(same.get().getCenter())) {
                log.info("Timesheet {} {} unchanged: id={}", kind, center, same.get().getId());
                return toResult(same.get());
            }
        }
        List<ReportRow> rows;
        try (InputStream in = source.content()) {
            rows = parser.parse(in, source.fileName());
        } catch (ApiException ex) {
            failWithoutRows(kind, source, ex.code(), ex.getMessage(), alert);
            throw ex;
        } catch (IOException ex) {
            ApiException wrapped = new ApiException(
                    HttpStatus.BAD_REQUEST,
                    TimesheetSyncErrorCode.SOURCE_UNAVAILABLE.code(),
                    "Unable to read Timesheet file: " + ex.getMessage());
            failWithoutRows(kind, source, wrapped.code(), wrapped.getMessage(), alert);
            throw wrapped;
        }
        return persist(kind, source, rows, recompute, alert, countryMap);
    }

    private SyncResult persist(
            String kind,
            Source source,
            List<ReportRow> rows,
            boolean recompute,
            boolean alert,
            CountryMap countryMap) {
        Instant now = clock.instant();
        GbsProcessCatalog catalog;
        List<ReportRow> effective = rows;
        List<PendingCountryIssue> countryIssues = List.of();
        try {
            catalog = processCatalogs.load();
            if ("MONTHLY".equals(kind)) {
                CountryMap map = countryMap != null ? countryMap : countries.load();
                MappedMonthly mapped = mapMonthly(rows, map, catalog);
                effective = mapped.rows();
                countryIssues = mapped.issues();
            }
        } catch (ApiException ex) {
            failWithoutRows(kind, source, ex.code(), ex.getMessage(), alert);
            throw ex;
        }
        String hash = hashRows(effective);
        String center = resolveCenter(source);
        var unchanged = syncRuns.findByKindAndStatusAndCenter(kind, "ACTIVE", center)
                .filter(active -> hash.equals(active.getDataHash()));
        if (!recompute && unchanged.isPresent() && !isManual(source)) {
            log.info("Timesheet {} {} hash unchanged: id={}", kind, center, unchanged.get().getId());
            return toResult(unchanged.get());
        }
        LocalDate previewDate = source.filenameDate() != null ? source.filenameDate() : previewDate(kind, rows);
        SourceSnapshot run = SourceSnapshot.startLoading(
                kind, previewDate, nextAttemptNo(kind, center, previewDate), now);
        run.setSource(source.driveItemId(), source.etag(), source.sourceType(), source.fileName());
        run.setCenter(resolveCenter(source));
        start(run);
        try {
            if ("DAILY".equals(kind)) {
                TimesheetDailyCalculator.Result computed = dailyCalculator.compute(
                        run.getId(), effective, now, source.filenameDate(), catalog, resolveCenter(source));
                return activateOrFail(run, effective.size(), hash, computed.issues(), () -> {
                    people.saveAll(computed.people());
                    positions.saveAll(computed.positions());
                    parents.saveAll(computed.parents());
                    seats.saveAll(computed.seats());
                });
            }
            TimesheetMonthlyCalculator.Result computed = monthlyCalculator.compute(
                    run.getId(), effective, now, source.filenameDate(), catalog, resolveCenter(source));
            List<SourceIssue> monthlyIssues = new ArrayList<>(computed.issues());
            for (PendingCountryIssue pending : countryIssues) {
                ReportRow row = pending.row();
                monthlyIssues.add(SourceIssue.error(
                        run.getId(),
                        TimesheetSyncErrorCode.UNMAPPED_COUNTRY,
                        pending.message(),
                        row.empId(),
                        row.empCcgid(),
                        row.empPositionId(),
                        row.pl3Code(),
                        row.sourceRow(),
                        now));
            }
            return activateOrFail(run, effective.size(), hash, monthlyIssues, () -> {
                processes.saveAll(computed.processes());
                scopes.saveAll(computed.scopes());
                kpis.saveAll(computed.kpis());
            });
        } catch (RuntimeException ex) {
            String code = errorCodeOf(ex);
            String message = userMessage(ex);
            if (!(ex instanceof ApiException)) {
                log.error("Timesheet {} persist failed unexpectedly: id={}", kind, run.getId(), ex);
            }
            if (!markFailed(run.getId(), code, message)) {
                log.info("Timesheet {} {} stopped, a newer sync replaced it: id={}", kind, center, run.getId());
                throw superseded();
            }
            try {
                persistRunIssueIfMissing(run.getId(), code, message, now);
            } catch (RuntimeException persistIssue) {
                log.warn("Timesheet {} could not persist a run-level issue: id={}", kind, run.getId(), persistIssue);
            }
            if (alert) {
                notifyFailed(run.getId());
            }
            throw ex instanceof ApiException ? ex : new ApiException(HttpStatus.CONFLICT, code, message);
        }
    }

    private MappedMonthly mapMonthly(List<ReportRow> rows, CountryMap map, GbsProcessCatalog catalog) {
        List<ReportRow> kept = new ArrayList<>();
        List<PendingCountryIssue> pending = new ArrayList<>();
        for (ReportRow row : rows) {
            if (!TimesheetRowValidator.inScope("MONTHLY", row, catalog)
                    || !TimesheetRowValidator.isCompleteMonthly(row)) {
                kept.add(row);
                continue;
            }
            CountryMap.Outcome outcome = map.convert(row.carrier(), row.customerCountry());
            if (!outcome.ok()) {
                pending.add(new PendingCountryIssue(row, outcome.message()));
                continue;
            }
            kept.add(row.withCustomerCountry(outcome.country()));
        }
        return new MappedMonthly(kept, pending);
    }

    private record MappedMonthly(List<ReportRow> rows, List<PendingCountryIssue> issues) {
    }

    private record PendingCountryIssue(ReportRow row, String message) {
    }

    private LocalDate previewDate(String kind, List<ReportRow> rows) {
        if ("DAILY".equals(kind)) {
            return rows.stream()
                    .map(ReportRow::date)
                    .filter(date -> date != null)
                    .findFirst()
                    .orElseGet(() -> LocalDate.now(clock));
        }
        return rows.stream()
                .map(row -> row.date() != null
                        ? row.date()
                        : row.month() == null ? null : row.month().withDayOfMonth(row.month().lengthOfMonth()))
                .filter(date -> date != null)
                .findFirst()
                .orElseGet(() -> LocalDate.now(clock));
    }

    private SyncResult activateOrFail(
            SourceSnapshot run,
            int rowCount,
            String dataHash,
            List<SourceIssue> computedIssues,
            Runnable persistRows) {
        if (!computedIssues.isEmpty()) {
            issues.saveAll(computedIssues);
        }
        List<SourceIssue> blocking = computedIssues.stream()
                .filter(issue -> !TimesheetRowValidator.isAdvisory(issue, run.getKind()))
                .toList();
        if (!blocking.isEmpty()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    blocking.getFirst().getCode(),
                    blocking.getFirst().getMessage());
        }
        activate(run.getId(), run.getKind(), run.getCenter(), rowCount, dataHash, persistRows);
        SourceSnapshot active = syncRuns.findById(run.getId()).orElseThrow();
        log.info(
                "Timesheet {} {} activated: id={} syncDate={} rows={}",
                active.getKind(),
                active.getCenter(),
                active.getId(),
                active.getSyncDate(),
                active.getRowCount());
        return new SyncResult(
                active.getId(),
                active.getKind(),
                active.getSyncDate(),
                active.getAttemptNo(),
                active.getStatus(),
                active.getRowCount(),
                active.getDataHash(),
                active.getCenter());
    }

    /**
     * Creates the run and closes every unfinished one it replaces. A run left behind
     * by a restart would otherwise look busy forever.
     */
    private void start(SourceSnapshot run) {
        transactionTemplate.executeWithoutResult(status -> {
            failOtherLoading(run);
            syncRuns.saveAndFlush(run);
            attachAudit(run);
        });
    }

    private void failOtherLoading(SourceSnapshot run) {
        int replaced = syncRuns.failOtherLoading(
                run.getKind(),
                run.getCenter(),
                "",
                run.getId(),
                TimesheetSyncErrorCode.SUPERSEDED.code(),
                TimesheetSyncErrorCode.SUPERSEDED_MESSAGE,
                clock.instant());
        if (replaced > 0) {
            log.warn("Timesheet {} {} replaced {} unfinished sync: id={}",
                    run.getKind(), run.getCenter(), replaced, run.getId());
        }
    }

    private static ApiException superseded() {
        return new ApiException(
                HttpStatus.CONFLICT,
                TimesheetSyncErrorCode.SUPERSEDED.code(),
                TimesheetSyncErrorCode.SUPERSEDED_MESSAGE);
    }

    /**
     * Stores the computed rows and makes the run current in one transaction. A run
     * replaced by a newer sync stops here, so it cannot overwrite newer data and
     * leaves no rows behind.
     */
    private void activate(
            UUID runId, String kind, String center, int rowCount, String dataHash, Runnable persistRows) {
        transactionTemplate.executeWithoutResult(status -> {
            Instant now = clock.instant();
            SourceSnapshot run = syncRuns.lockById(runId)
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.CONFLICT,
                            TimesheetSyncErrorCode.COUNT_MISMATCH.code(),
                            "Sync run disappeared before activation."));
            if (!"LOADING".equals(run.getStatus())) {
                throw superseded();
            }
            persistRows.run();
            failOtherLoading(run);
            syncRuns.archiveOtherActive(kind, center, run.getId(), now);
            run.markActive(rowCount, dataHash, now);
            syncRuns.saveAndFlush(run);
            dropStaleComputed(kind, center, run.getId());
            if (domainHeadSeats != null && "DAILY".equals(kind)) {
                domainHeadSeats.syncFromDaily(center, run.getId());
            }
        });
    }

    private void dropStaleComputed(String kind, String center, UUID keepRunId) {
        if ("DAILY".equals(kind)) {
            int seatsDropped = seats.deleteStaleForCenter(kind, center, keepRunId);
            int parentsDropped = parents.deleteStaleForCenter(kind, center, keepRunId);
            int peopleDropped = people.deleteStaleForCenter(kind, center, keepRunId);
            int positionsDropped = positions.deleteStaleForCenter(kind, center, keepRunId);
            log.info(
                    "Timesheet DAILY {} kept computed rows for {}; dropped seats={} parents={} people={} positions={}",
                    center,
                    keepRunId,
                    seatsDropped,
                    parentsDropped,
                    peopleDropped,
                    positionsDropped);
            return;
        }
        int scopesDropped = scopes.deleteStaleForCenter(kind, center, keepRunId);
        int processesDropped = processes.deleteStaleForCenter(kind, center, keepRunId);
        int kpisDropped = kpis.deleteStaleForCenter(kind, center, keepRunId);
        log.info(
                "Timesheet MONTHLY {} kept computed rows for {}; dropped links={} processes={} kpis={}",
                center,
                keepRunId,
                scopesDropped,
                processesDropped,
                kpisDropped);
    }

    private void failWithoutRows(String kind, Source source, String code, String message, boolean alert) {
        Instant now = clock.instant();
        LocalDate date = source.filenameDate() != null ? source.filenameDate() : LocalDate.now(clock);
        SourceSnapshot run = SourceSnapshot.startLoading(
                kind, date, nextAttemptNo(kind, resolveCenter(source), date), now);
        run.setSource(source.driveItemId(), source.etag(), source.sourceType(), source.fileName());
        run.setCenter(resolveCenter(source));
        run.markFailed(code, sanitize(message), now);
        syncRuns.save(run);
        attachAudit(run);
        persistRunIssueIfMissing(run.getId(), code, sanitize(message), now);
        if (alert) {
            notifyFailed(run.getId());
        }
    }

    private void attachAudit(SourceSnapshot run) {
        run.setLatestAuditEventId(audits.recordSync(run).getId());
        syncRuns.save(run);
    }

    private void persistRunIssueIfMissing(UUID runId, String code, String message, Instant now) {
        if (!issues.findBySyncRunIdOrderBySourceRowAscCreatedAtAsc(runId).isEmpty()) {
            return;
        }
        issues.save(SourceIssue.error(runId, code, message, null, null, null, null, null, now));
    }

    private static String normalizeKind(String kind) {
        String normalized = kind.trim().toUpperCase(Locale.ROOT);
        if (!"DAILY".equals(normalized) && !"MONTHLY".equals(normalized)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    TimesheetSyncErrorCode.INVALID_HEADER.code(),
                    "Unknown Timesheet kind: " + kind);
        }
        return normalized;
    }

    private static String guessKind(String fileName) {
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        return lower.contains("monthly") ? "MONTHLY" : "DAILY";
    }

    private static String resolveCenter(Source source) {
        return TimesheetReportName.parse(source == null ? null : source.fileName())
                .map(TimesheetReportName.Parsed::region)
                .map(String::trim)
                .orElse("");
    }

    private static boolean isManual(Source source) {
        return source != null && "MANUAL".equalsIgnoreCase(source.sourceType());
    }

    private static SyncResult toResult(SourceSnapshot run) {
        return new SyncResult(
                run.getId(),
                run.getKind(),
                run.getSyncDate(),
                run.getAttemptNo(),
                run.getStatus(),
                run.getRowCount(),
                run.getDataHash(),
                run.getCenter());
    }

    private void notifyFailed(UUID runId) {
        if (alertNotifier != null) {
            alertNotifier.notifyFailed(runId);
        }
    }

    /**
     * @return false when a newer sync already replaced the run, so its reason is kept
     */
    private boolean markFailed(UUID runId, String errorCode, String message) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> syncRuns.lockById(runId)
                .filter(run -> "LOADING".equals(run.getStatus()))
                .map(run -> {
                    run.markFailed(errorCode, message, clock.instant());
                    syncRuns.save(run);
                    return true;
                })
                .orElse(false)));
    }

    private short nextAttemptNo(String kind, String center, LocalDate syncDate) {
        Short max = syncRuns.findMaxAttemptNo(kind, center, syncDate);
        int next = (max == null ? 0 : max) + 1;
        if (next > Short.MAX_VALUE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    TimesheetSyncErrorCode.COUNT_MISMATCH.code(),
                    "Too many sync attempts for " + kind + " " + syncDate);
        }
        return (short) next;
    }

    private static String hashRows(List<ReportRow> rows) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (ReportRow row : rows) {
                digest.update(String.valueOf(row.sourceRow()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.date()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.month()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.empCcgid()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.empJobRole()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.empPositionId()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.supervisorPositionId()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.pl3Code()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.center()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.domain()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.pl1()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.pl2()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.pl3Name()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.carrier()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.site()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.customerCountry()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '|');
                digest.update(String.valueOf(row.hc() == null ? "" : row.hc().value()).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '\n');
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String errorCodeOf(RuntimeException ex) {
        if (ex instanceof ApiException api) {
            return api.code();
        }
        if (isActiveConstraint(ex)) {
            return TimesheetSyncErrorCode.CUTOVER_CONFLICT.code();
        }
        return TimesheetSyncErrorCode.COUNT_MISMATCH.code();
    }

    private static String userMessage(RuntimeException ex) {
        if (ex instanceof ApiException api) {
            return sanitize(api.getMessage());
        }
        if (isActiveConstraint(ex)) {
            return "Could not replace the current ACTIVE Timesheet snapshot. Retry the sync.";
        }
        return "Timesheet sync failed unexpectedly.";
    }

    private static boolean isActiveConstraint(Throwable ex) {
        for (Throwable current = ex; current != null; current = current.getCause()) {
            String text = current.getMessage() == null ? "" : current.getMessage();
            if (text.contains("uk_timesheet_one_active_run_per_kind_center")
                    || text.contains("uk_timesheet_one_active_run_per_kind")) {
                return true;
            }
        }
        return false;
    }

    private static String sanitize(String message) {
        if (message == null) {
            return "Timesheet sync failed.";
        }
        if (message.contains("uk_timesheet_one_active_run_per_kind_center")
                || message.contains("uk_timesheet_one_active_run_per_kind")
                || looksLikeSql(message)) {
            return "Timesheet sync failed unexpectedly.";
        }
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }

    private static boolean looksLikeSql(String message) {
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("batch entry")
                || lower.contains("duplicate key")
                || lower.contains("sql [")
                || lower.contains("could not execute");
    }

    /**
     * Successful or skipped sync.
     */
    public record SyncResult(
            UUID id,
            String kind,
            LocalDate syncDate,
            short attemptNo,
            String status,
            Integer rowCount,
            String dataHash,
            String center) {
    }
}
