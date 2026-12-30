package com.cmacgm.gbs.rst.api.timesheet.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.cmacgm.gbs.rst.api.audit.api.dto.AuditActorView;
import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.common.logging.RequestId;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.SourceDataAccess;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceAlert;
import com.cmacgm.gbs.rst.api.timesheet.domain.TimesheetSyncErrorCode;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceIssue;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceAlertRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceIssueRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotSpecification;

/**
 * LTH monitor and manual upload.
 */
@Service
public class TimesheetSyncAdminService {

    private static final Logger log = LoggerFactory.getLogger(TimesheetSyncAdminService.class);
    private static final int MAX_ISSUE_QUERY_LENGTH = 80;
    private static final Pattern ISSUE_CODE_TOKEN = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,39}");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern MISSING_FIELD = Pattern.compile("(?i)^Missing (.+)\\.$");
    private static final int MAX_RECIPIENTS = 20;
    private static final List<String> INTERIM_KINDS = List.of("MYHR", "SHARED_KPI");

    private final SourceSnapshotRepository syncRuns;
    private final SourceIssueRepository issues;
    private final SourceAlertRepository alerts;
    private final TimesheetSyncService syncService;
    private final AuditRecorder audits;
    private final MicrosoftGraphService graph;
    private final Clock clock;
    private final CenterSourceService centerSources;
    private final AtomicBoolean sharePointSyncRunning = new AtomicBoolean(false);

    /**
     * @param syncRuns run headers
     * @param issues issue rows
     * @param alerts alert config
     * @param syncService pipeline
     * @param audits who triggered each run
     * @param graph source file download
     * @param clock timestamps
     * @param centerSources which centers still use Timesheet
     */
    public TimesheetSyncAdminService(
            SourceSnapshotRepository syncRuns,
            SourceIssueRepository issues,
            SourceAlertRepository alerts,
            TimesheetSyncService syncService,
            AuditRecorder audits,
            MicrosoftGraphService graph,
            Clock clock,
            CenterSourceService centerSources) {
        this.syncRuns = syncRuns;
        this.issues = issues;
        this.alerts = alerts;
        this.syncService = syncService;
        this.audits = audits;
        this.graph = graph;
        this.clock = clock;
        this.centerSources = centerSources;
    }

    /**
     * @param kind optional DAILY or MONTHLY
     * @param status optional run status
     * @param center optional GBS center
     * @param sourceType optional SHAREPOINT or MANUAL
     * @param dateFrom inclusive sync date
     * @param dateTo inclusive sync date
     * @param page 1-based page
     * @param pageSize page size
     * @param principal caller; an LTH is limited to the identity Center and Daily or Monthly
     * @return ACTIVE snapshots and a page of recent runs
     */
    @Transactional(readOnly = true)
    public Overview overview(
            String kind,
            String status,
            String center,
            String sourceType,
            LocalDate dateFrom,
            LocalDate dateTo,
            int page,
            int pageSize,
            String sort,
            String direction,
            RstPrincipal principal) {
        int safePageSize = Math.min(100, Math.max(1, pageSize));
        int safePage = Math.max(1, page);
        String onlyCenter = null;
        if (SourceDataAccess.centerScoped(principal)) {
            if (isInterimKind(kind) || isGlobalKind(kind)) {
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "source-global-forbidden",
                        "MyHR and SKPI files cover more than one Center.");
            }
            onlyCenter = SourceDataAccess.ownCenter(principal);
            center = onlyCenter;
        }
        boolean interim = isInterimKind(kind);
        Specification<SourceSnapshot> spec = SourceSnapshotSpecification.filtered(
                interim ? null : kind, status, center, sourceType, dateFrom, dateTo);
        if (interim) {
            spec = spec.and((root, query, builder) -> root.get("kind").in(INTERIM_KINDS));
        } else if (limitsToTimesheetCenters(kind)) {
            spec = spec.and(timesheetCenters());
            if (kind == null || kind.isBlank()) {
                spec = spec.and((root, query, builder) -> root.get("kind").in("DAILY", "MONTHLY"));
            }
        }
        Page<SourceSnapshot> runs = syncRuns.findAll(
                spec, PageRequest.of(safePage - 1, safePageSize, SourceSnapshotListSort.toSort(sort, direction)));
        return new Overview(snapshots("DAILY", onlyCenter), snapshots("MONTHLY", onlyCenter), headers(runs));
    }

    /**
     * Streams the source file stored on SharePoint for this run.
     *
     * @param id run
     * @return file name and bytes
     */
    @Transactional(readOnly = true)
    public FileDownload downloadSource(UUID id, RstPrincipal principal) {
        SourceSnapshot run = syncRuns.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Source data run not found."));
        SourceDataAccess.requireOwnSnapshot(principal, run.getKind(), run.getCenter());
        String itemId = run.getSourceDriveItemId();
        if (itemId == null || itemId.isBlank()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FILE_UNAVAILABLE", "File is no longer available.");
        }
        try {
            String fileName = run.getSourceFileName() == null || run.getSourceFileName().isBlank()
                    ? "timesheet.xlsx"
                    : run.getSourceFileName();
            return new FileDownload(fileName, graph.getDriveItemBytesById(itemId));
        } catch (RuntimeException ex) {
            throw new ApiException(HttpStatus.NOT_FOUND, "FILE_UNAVAILABLE", "File is no longer available.");
        }
    }

    /**
     * @param id run
     * @param page 1-based page
     * @param pageSize page size
     * @param q optional text filter (row, message, CCGID, position, PL3)
     * @param code optional issue-code chip
     * @return detail with a page of issues and code counts
     */
    @Transactional(readOnly = true)
    public RunDetail run(UUID id, int page, int pageSize, String q, String code, RstPrincipal principal) {
        SourceSnapshot run = syncRuns.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Source data run not found."));
        SourceDataAccess.requireOwnSnapshot(principal, run.getKind(), run.getCenter());
        List<IssueView> merged = mergeBySourceRow(issues.findBySyncRunIdOrderBySourceRowAscCreatedAtAsc(id));
        if (merged.isEmpty() && run.getErrorCode() != null) {
            merged = List.of(runLevelIssue(run));
        }
        List<IssueView> byQuery = filterIssues(merged, q, null);
        List<IssueView> filtered = filterIssues(byQuery, null, code);
        return new RunDetail(
                toHeader(run),
                PageResponse.ofList(filtered, page, pageSize),
                summarizeCodes(byQuery),
                byQuery.size());
    }

    private IssueView runLevelIssue(SourceSnapshot run) {
        return new IssueView(
                run.getId(),
                run.getErrorCode(),
                run.getErrorMessage() == null || run.getErrorMessage().isBlank()
                        ? failedRunMessage(run.getKind())
                        : run.getErrorMessage(),
                null,
                null,
                null,
                null);
    }

    private static String failedRunMessage(String kind) {
        if ("MYHR".equals(kind)) {
            return "MyHR sync failed.";
        }
        if ("SHARED_KPI".equals(kind)) {
            return "SKPI sync failed.";
        }
        return "Timesheet sync failed.";
    }

    /**
     * @return current failure-alert config
     */
    @Transactional(readOnly = true)
    public AlertConfig alert() {
        SourceAlert row = alerts.findById(SourceAlert.SINGLETON_ID)
                .orElseGet(SourceAlert::disabled);
        return new AlertConfig(row.isEnabled(), parseRecipients(row.getRecipients()));
    }

    /**
     * Replaces the failure-alert config.
     *
     * @param principal LTH
     * @param request new config
     * @return saved config
     */
    @Transactional
    public AlertConfig saveAlert(RstPrincipal principal, AlertConfig request) {
        AlertConfig incoming = request == null ? new AlertConfig(false, List.of()) : request;
        List<String> recipients = normalizeRecipients(incoming.recipients());
        if (incoming.enabled() && recipients.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_ALERT",
                    "At least one recipient is required when email alerts are enabled.");
        }
        SourceAlert row = alerts.findById(SourceAlert.SINGLETON_ID)
                .orElseGet(SourceAlert::disabled);
        AuditDetail detail = AuditDetail.builder()
                .change("Email alerts", row.isEnabled() ? "On" : "Off", incoming.enabled() ? "On" : "Off")
                .members("Recipients", parseRecipients(row.getRecipients()), recipients)
                .build();
        row.replace(
                incoming.enabled(),
                String.join("\n", recipients),
                clock.instant(),
                principal == null ? "SYSTEM" : principal.ccgid());
        alerts.save(row);
        if (detail != null) {
            audits.recordCurrent(AuditObject.syncAlert(), AuditAction.UPDATE, detail);
        }
        return new AlertConfig(row.isEnabled(), recipients);
    }

    /**
     * Starts a SharePoint sync for the selected kinds. Returns while the work
     * continues. The signed-in user stays on the worker thread so each run is
     * audited as that person, not {@code SYSTEM}. Each newest file is recomputed,
     * and that run reads the GBS Process list and, for Monthly, the country standards.
     *
     * @param principal global admin
     * @param kinds DAILY, MONTHLY, or both
     * @return running status
     */
    public SharePointSyncStatus startSharePointSync(
            RstPrincipal principal, List<String> kinds, List<String> requestedCenters) {
        SourceDataAccess.requireGlobal(principal);
        List<String> selected = timesheetKinds(kinds);
        Set<String> centers = centerSources.requireSyncCenters(CenterSource.TIMESHEET, requestedCenters);
        if (!sharePointSyncRunning.compareAndSet(false, true)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    TimesheetSyncErrorCode.SYNC_IN_PROGRESS.code(),
                    "A SharePoint Timesheet sync is already running.");
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String actor = principal == null ? "SYSTEM" : principal.ccgid();
        try {
            Thread.ofVirtual().name("timesheet-sharepoint-sync").start(
                    RequestId.carry(() -> runSharePointSync(authentication, actor, selected, centers)));
        } catch (RuntimeException ex) {
            sharePointSyncRunning.set(false);
            throw ex;
        }
        return new SharePointSyncStatus(true);
    }

    /**
     * Keeps Daily before Monthly. Blank and unknown kinds are rejected.
     *
     * @param kinds requested kinds
     * @return selected kinds
     */
    static List<String> timesheetKinds(List<String> kinds) {
        if (kinds == null || kinds.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    TimesheetSyncErrorCode.INVALID_HEADER.code(),
                    "Select Daily, Monthly, or both.");
        }
        Set<String> selected = new LinkedHashSet<>();
        for (String kind : kinds) {
            if (kind == null || kind.isBlank()) {
                continue;
            }
            String normalized = kind.trim().toUpperCase(Locale.ROOT);
            if (!"DAILY".equals(normalized) && !"MONTHLY".equals(normalized)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        TimesheetSyncErrorCode.INVALID_HEADER.code(),
                        "Unsupported Timesheet kind: " + kind.trim());
            }
            selected.add(normalized);
        }
        if (selected.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    TimesheetSyncErrorCode.INVALID_HEADER.code(),
                    "Select Daily, Monthly, or both.");
        }
        List<String> ordered = new ArrayList<>();
        if (selected.contains("DAILY")) {
            ordered.add("DAILY");
        }
        if (selected.contains("MONTHLY")) {
            ordered.add("MONTHLY");
        }
        return List.copyOf(ordered);
    }

    /**
     * @param principal global admin
     * @return whether a manual SharePoint sync is still in progress
     */
    public SharePointSyncStatus sharePointSyncStatus(RstPrincipal principal) {
        SourceDataAccess.requireGlobal(principal);
        return new SharePointSyncStatus(sharePointSyncRunning.get());
    }

    private void runSharePointSync(
            Authentication authentication, String actor, List<String> kinds, Set<String> centers) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        log.info("Manual SharePoint Timesheet sync starting: actor={} kinds={} centers={}", actor, kinds, centers);
        try {
            for (String kind : kinds) {
                runSharePointKind(kind, actor, centers);
            }
            log.info("Manual SharePoint Timesheet sync finished: actor={} kinds={}", actor, kinds);
        } finally {
            SecurityContextHolder.clearContext();
            sharePointSyncRunning.set(false);
        }
    }

    /**
     * Marks one ACTIVE Daily or Monthly as ready for a pending switch onto Timesheet.
     * The Center keeps its current source until an ADMIN confirms the switch.
     *
     * @param centers pending switches
     * @param result sync result
     */
    public static void noteSynced(CenterSourceService centers, TimesheetSyncService.SyncResult result) {
        if ("ACTIVE".equals(result.status())) {
            centers.noteKindSynced(result.center(), CenterSource.TIMESHEET, "DAILY".equals(result.kind()));
        }
    }

    private void runSharePointKind(String kind, String actor, Set<String> centers) {
        try {
            List<TimesheetSyncService.SyncResult> results = syncService.syncFromSharePoint(kind, true, centers);
            results.forEach(result -> noteSynced(centerSources, result));
        } catch (RuntimeException ex) {
            log.error(
                    "Manual SharePoint Timesheet sync failed: kind={} actor={} {}",
                    kind,
                    actor,
                    ex.getMessage(),
                    ex);
        }
    }

    /**
     * Stores the file on SharePoint Manual/Timesheet and syncs immediately.
     * An ACTIVE result also makes that kind ready for a pending switch onto Timesheet.
     * The signed-in user is recorded on the sync audit event.
     *
     * @param file upload
     * @return result header
     */
    public RunHeader upload(MultipartFile file, RstPrincipal principal) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, TimesheetSyncErrorCode.INVALID_HEADER.code(), "Timesheet file is required.");
        }
        String name = file.getOriginalFilename() == null ? "upload.xlsx" : file.getOriginalFilename();
        String fileCenter = TimesheetReportName.parse(name)
                .map(TimesheetReportName.Parsed::region)
                .orElse(null);
        if (SourceDataAccess.centerScoped(principal)) {
            String own = SourceDataAccess.ownCenter(principal);
            if (!own.equals(fileCenter)) {
                throw new ApiException(
                        HttpStatus.FORBIDDEN,
                        "source-center-forbidden",
                        "Source Data is limited to Center " + own + ".");
            }
        }
        if (fileCenter != null && !centerSources.timesheetReadable(fileCenter)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "source-mode-mismatch",
                    "This Center uses MyHR and SKPI. Timesheet Monthly is not imported.");
        }
        TimesheetSyncService.SyncResult result;
        try {
            result = syncService.syncUploaded(name, file.getBytes());
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    TimesheetSyncErrorCode.SOURCE_UNAVAILABLE.code(),
                    "Unable to read uploaded Timesheet file.");
        }
        noteSynced(centerSources, result);
        return toHeader(syncRuns.findById(result.id()).orElseThrow());
    }

    private List<RunHeader> snapshots(String kind, String onlyCenter) {
        Set<String> allowed = timesheetCenterNames();
        List<SourceSnapshot> rows = syncRuns.findByKindAndStatus(kind, "ACTIVE").stream()
                .filter(run -> allowed.contains(run.getCenter()))
                .filter(run -> onlyCenter == null || onlyCenter.equals(run.getCenter()))
                .toList();
        Map<UUID, AuditActorView> created = createdBy(rows);
        return rows.stream().map(run -> toHeader(run, created.get(run.getId()))).toList();
    }

    /**
     * Kind token for the MyHR and SKPI list when no single kind is selected.
     */
    private static boolean isInterimKind(String kind) {
        return kind != null && "INTERIM".equalsIgnoreCase(kind.trim());
    }

    private static boolean isGlobalKind(String kind) {
        if (kind == null || kind.isBlank()) {
            return false;
        }
        String normalized = kind.trim().toUpperCase(Locale.ROOT);
        return "MYHR".equals(normalized) || "SHARED_KPI".equals(normalized);
    }

    /**
     * Daily and Monthly history belongs to centers that still use Timesheet.
     * MyHR and SKPI uploads are global and stay on their own list.
     */
    private static boolean limitsToTimesheetCenters(String kind) {
        if (kind == null || kind.isBlank()) {
            return true;
        }
        String normalized = kind.trim().toUpperCase(Locale.ROOT);
        return "DAILY".equals(normalized) || "MONTHLY".equals(normalized);
    }

    private Specification<SourceSnapshot> timesheetCenters() {
        Set<String> allowed = timesheetCenterNames();
        if (allowed.isEmpty()) {
            return (root, query, builder) -> builder.disjunction();
        }
        return (root, query, builder) -> root.get("center").in(allowed);
    }

    private Set<String> timesheetCenterNames() {
        return centerSources.centersWith(CenterSource.TIMESHEET);
    }

    private PageResponse<RunHeader> headers(Page<SourceSnapshot> page) {
        Map<UUID, AuditActorView> created = createdBy(page.getContent());
        return PageResponse.from(page, run -> toHeader(run, created.get(run.getId())));
    }

    private Map<UUID, AuditActorView> createdBy(List<SourceSnapshot> rows) {
        return audits.createdBy(
                AuditEntityType.TIMESHEET_SYNC,
                rows.stream().map(SourceSnapshot::getId).toList());
    }

    private RunHeader toHeader(SourceSnapshot run) {
        return toHeader(run, audits.createdBy(AuditEntityType.TIMESHEET_SYNC, run.getId()));
    }

    private RunHeader toHeader(SourceSnapshot run, AuditActorView createdBy) {
        String itemId = run.getSourceDriveItemId();
        return new RunHeader(
                run.getId(),
                run.getKind(),
                run.getStatus(),
                run.getSyncDate(),
                run.getCenter(),
                run.getAttemptNo(),
                run.getRowCount(),
                run.getSourceType(),
                run.getSourceFileName(),
                run.getSourceEtag(),
                itemId != null && !itemId.isBlank(),
                createdBy,
                run.getErrorCode(),
                run.getErrorMessage(),
                run.getStartedAt(),
                run.getCompletedAt());
    }

    /**
     * Filters merged issue rows by optional text and code. Text matches row,
     * message, CCGID, position, PL3, or code.
     *
     * @param issues merged rows
     * @param q optional text
     * @param code optional issue code token
     * @return matching rows in the original order
     */
    static List<IssueView> filterIssues(List<IssueView> issues, String q, String code) {
        String query = normalizeIssueQuery(q);
        String codeFilter = normalizeIssueCode(code);
        List<IssueView> source = issues == null ? List.of() : issues;
        if (query.isEmpty() && codeFilter.isEmpty()) {
            return List.copyOf(source);
        }
        List<IssueView> matched = new ArrayList<>();
        for (IssueView issue : source) {
            if (!query.isEmpty() && !matchesIssueQuery(issue, query)) {
                continue;
            }
            if (!codeFilter.isEmpty() && !hasIssueCode(issue, codeFilter)) {
                continue;
            }
            matched.add(issue);
        }
        return List.copyOf(matched);
    }

    /**
     * Counts distinct issue-code tokens. Combined codes such as
     * {@code MISSING_FIELD, INVALID_HC} increment both tokens.
     *
     * @param issues rows after the text filter
     * @return counts, highest first
     */
    static List<IssueCodeCount> summarizeCodes(List<IssueView> issues) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (IssueView issue : issues == null ? List.<IssueView>of() : issues) {
            for (String token : codesOf(issue)) {
                counts.merge(token, 1L, Long::sum);
            }
        }
        List<IssueCodeCount> summaries = new ArrayList<>();
        counts.forEach((token, count) -> summaries.add(new IssueCodeCount(token, count)));
        summaries.sort(
                Comparator.comparingLong(IssueCodeCount::count)
                        .reversed()
                        .thenComparing(IssueCodeCount::code));
        return List.copyOf(summaries);
    }

    static String normalizeIssueQuery(String q) {
        if (q == null) {
            return "";
        }
        String trimmed = q.trim();
        if (trimmed.length() > MAX_ISSUE_QUERY_LENGTH) {
            return trimmed.substring(0, MAX_ISSUE_QUERY_LENGTH);
        }
        return trimmed;
    }

    static String normalizeIssueCode(String code) {
        if (code == null) {
            return "";
        }
        String trimmed = code.trim();
        if (trimmed.isEmpty() || !ISSUE_CODE_TOKEN.matcher(trimmed).matches()) {
            return "";
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    static boolean matchesIssueQuery(IssueView issue, String query) {
        if (issue == null || query == null || query.isEmpty()) {
            return true;
        }
        String needle = query.toLowerCase(Locale.ROOT);
        return containsFolded(issue.code(), needle)
                || containsFolded(issue.message(), needle)
                || containsFolded(issue.empCcgid(), needle)
                || containsFolded(issue.positionId(), needle)
                || containsFolded(issue.pl3Code(), needle)
                || (issue.sourceRow() != null && String.valueOf(issue.sourceRow()).contains(needle));
    }

    static boolean hasIssueCode(IssueView issue, String code) {
        if (code == null || code.isEmpty()) {
            return true;
        }
        for (String token : codesOf(issue)) {
            if (token.equalsIgnoreCase(code)) {
                return true;
            }
        }
        return false;
    }

    static List<String> codesOf(IssueView issue) {
        if (issue == null || issue.code() == null || issue.code().isBlank()) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        for (String part : issue.code().split(",")) {
            String token = part.trim();
            if (!token.isEmpty() && !tokens.contains(token)) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private static boolean containsFolded(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    /**
     * One display row per Excel source row. File-level issues stay separate.
     *
     * @param rows persisted issues in source-row order
     * @return merged views
     */
    static List<IssueView> mergeBySourceRow(List<SourceIssue> rows) {
        List<IssueView> merged = new ArrayList<>();
        List<SourceIssue> bucket = new ArrayList<>();
        Integer currentRow = null;
        for (SourceIssue issue : rows == null ? List.<SourceIssue>of() : rows) {
            Integer sourceRow = issue.getSourceRow();
            if (sourceRow == null) {
                flushMergedRow(merged, bucket);
                currentRow = null;
                merged.add(toIssueView(issue));
                continue;
            }
            if (currentRow != null && !currentRow.equals(sourceRow)) {
                flushMergedRow(merged, bucket);
            }
            currentRow = sourceRow;
            bucket.add(issue);
        }
        flushMergedRow(merged, bucket);
        return merged;
    }

    private static void flushMergedRow(List<IssueView> merged, List<SourceIssue> bucket) {
        if (bucket.isEmpty()) {
            return;
        }
        merged.add(toMergedIssue(bucket));
        bucket.clear();
    }

    private static IssueView toMergedIssue(List<SourceIssue> bucket) {
        SourceIssue first = bucket.get(0);
        if (bucket.size() == 1) {
            return toIssueView(first);
        }
        Set<String> codes = new LinkedHashSet<>();
        for (SourceIssue issue : bucket) {
            if (issue.getCode() != null && !issue.getCode().isBlank()) {
                codes.add(issue.getCode());
            }
        }
        return new IssueView(
                first.getId(),
                codes.isEmpty() ? first.getCode() : String.join(", ", codes),
                mergeMessages(bucket),
                firstNonBlank(bucket, SourceIssue::getEmpCcgid),
                firstNonBlank(bucket, SourceIssue::getPositionId),
                firstNonBlank(bucket, SourceIssue::getPl3Code),
                first.getSourceRow());
    }

    private static IssueView toIssueView(SourceIssue issue) {
        return new IssueView(
                issue.getId(),
                issue.getCode(),
                displayIssueMessage(issue),
                issue.getEmpCcgid(),
                issue.getPositionId(),
                issue.getPl3Code(),
                issue.getSourceRow());
    }

    private static String mergeMessages(List<SourceIssue> bucket) {
        List<String> missing = new ArrayList<>();
        List<String> others = new ArrayList<>();
        for (SourceIssue issue : bucket) {
            String text = displayIssueMessage(issue);
            if (text.isBlank()) {
                continue;
            }
            Matcher matcher = MISSING_FIELD.matcher(text);
            if (matcher.matches()) {
                String field = matcher.group(1).trim();
                if (!field.isEmpty() && !missing.contains(field)) {
                    missing.add(field);
                }
                continue;
            }
            if (!others.contains(text)) {
                others.add(text);
            }
        }
        List<String> parts = new ArrayList<>();
        if (!missing.isEmpty()) {
            parts.add("Missing " + String.join(", ", missing) + ".");
        }
        parts.addAll(others);
        return String.join(" ", parts);
    }

    private static String displayIssueMessage(SourceIssue issue) {
        String text = issue.getMessage() == null ? "" : issue.getMessage().trim();
        if (issue.getSourceRow() != null) {
            text = text.replaceFirst("(?i)^Row\\s+" + issue.getSourceRow() + "\\s+", "");
            text = text.replaceFirst("(?i)^is missing ", "Missing ");
            text = text.replaceFirst("(?i)^date ", "Date ");
        }
        return text;
    }

    private static String firstNonBlank(
            List<SourceIssue> bucket, java.util.function.Function<SourceIssue, String> getter) {
        for (SourceIssue issue : bucket) {
            String value = getter.apply(issue);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    static List<String> parseRecipients(String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> recipients = new ArrayList<>();
        for (String raw : stored.split("[,;\\n\\r]+")) {
            String email = raw.trim();
            if (email.isEmpty() || !EMAIL.matcher(email).matches()) {
                continue;
            }
            if (seen.add(email.toLowerCase(Locale.ROOT))) {
                recipients.add(email);
            }
        }
        return List.copyOf(recipients);
    }

    private static List<String> normalizeRecipients(List<String> incoming) {
        Set<String> seen = new LinkedHashSet<>();
        List<String> recipients = new ArrayList<>();
        for (String raw : incoming == null ? List.<String>of() : incoming) {
            if (raw == null) {
                continue;
            }
            String email = raw.trim();
            if (email.isEmpty()) {
                continue;
            }
            if (!EMAIL.matcher(email).matches()) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST, "INVALID_ALERT", "Invalid email address: " + email);
            }
            String key = email.toLowerCase(Locale.ROOT);
            if (seen.add(key)) {
                recipients.add(email);
            }
        }
        if (recipients.size() > MAX_RECIPIENTS) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_ALERT",
                    "At most " + MAX_RECIPIENTS + " recipients are allowed.");
        }
        return List.copyOf(recipients);
    }

    public record Overview(List<RunHeader> daily, List<RunHeader> monthly, PageResponse<RunHeader> runs) {
    }

    /**
     * @param running true while a manual SharePoint sync is in progress
     */
    public record SharePointSyncStatus(boolean running) {
    }

    /**
     * @param kinds DAILY, MONTHLY, or both
     */
    public record SharePointSyncRequest(List<String> kinds, List<String> centers) {
    }

    public record AlertConfig(boolean enabled, List<String> recipients) {
    }

    public record RunDetail(
            RunHeader run,
            PageResponse<IssueView> issues,
            List<IssueCodeCount> summaries,
            long queryTotal) {
    }

    public record IssueCodeCount(String code, long count) {
    }

    public record FileDownload(String fileName, byte[] content) {
    }

    public record RunHeader(
            UUID id,
            String kind,
            String status,
            LocalDate syncDate,
            String center,
            short attemptNo,
            Integer rowCount,
            String sourceType,
            String sourceFileName,
            String sourceEtag,
            boolean hasSourceFile,
            AuditActorView createdBy,
            String errorCode,
            String errorMessage,
            Instant startedAt,
            Instant completedAt) {
    }

    public record IssueView(
            UUID id,
            String code,
            String message,
            String empCcgid,
            String positionId,
            String pl3Code,
            Integer sourceRow) {
    }
}
