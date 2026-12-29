package com.cmacgm.gbs.rst.api.sourcedata.application;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.excel.ExcelSheets;
import com.cmacgm.gbs.rst.api.delegation.domain.DelegationStatus;
import com.cmacgm.gbs.rst.api.delegation.persistence.DelegationRepository;
import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadSeatSync;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadAssigneeRepository;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterLthRepository;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseToolkitSnapshot;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.Assignment;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.DelegationItem;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.ExerciseItem;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.Section;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.ToolkitItem;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceSwitchImpact.Work;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Edge;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Hc;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Line;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView.Scope;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.SourceSwitchRepository;
import com.cmacgm.gbs.rst.api.timesheet.domain.ProcessScope;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.toolkit.domain.Toolkit;
import com.cmacgm.gbs.rst.api.workflow.domain.ExerciseLifecycle;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessInstance;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessTask;
import com.cmacgm.gbs.rst.api.workflow.domain.TaskActor;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shows what a pending source switch would change, then performs it when an ADMIN
 * confirms. The preview only reads; the Center keeps its current source until then.
 */
@Service
public class SourceSwitchService {

    /** Rows of one section sent to the page. The Excel file has every row. */
    static final int PAGE_ROWS = 200;

    private static final Logger log = LoggerFactory.getLogger(SourceSwitchService.class);

    private final CenterSourceService centers;
    private final SourceSwitchRepository data;
    private final SourceSnapshotRepository snapshots;
    private final ProcessInstanceRepository workflows;
    private final DelegationRepository delegations;
    private final CenterDomainHeadAssigneeRepository domainHeads;
    private final CenterLthRepository lths;
    private final DomainHeadSeatSync seats;
    private final AuditRecorder audits;

    /**
     * @param centers current and pending mode
     * @param data both sources by snapshot id
     * @param snapshots ACTIVE snapshots
     * @param workflows approval state of the Exercises
     * @param delegations open position coverage
     * @param domainHeads Center Roles Domain Heads
     * @param lths Center Roles Local Transformation Head
     * @param seats configured seats rebuilt after the switch
     * @param audits who changed the source of a Center
     */
    public SourceSwitchService(
            CenterSourceService centers,
            SourceSwitchRepository data,
            SourceSnapshotRepository snapshots,
            ProcessInstanceRepository workflows,
            DelegationRepository delegations,
            CenterDomainHeadAssigneeRepository domainHeads,
            CenterLthRepository lths,
            DomainHeadSeatSync seats,
            AuditRecorder audits) {
        this.centers = centers;
        this.data = data;
        this.snapshots = snapshots;
        this.workflows = workflows;
        this.delegations = delegations;
        this.domainHeads = domainHeads;
        this.lths = lths;
        this.seats = seats;
        this.audits = audits;
    }

    /**
     * Sets or cancels the pending source of a Center. The current source does not change here.
     *
     * @param center GBS center
     * @param mode TIMESHEET or MYHR_SKPI
     * @return saved row
     */
    @Transactional
    public CenterSource schedule(String center, String mode) {
        CenterSource before = centers.find(center);
        String current = before == null ? null : before.getSourceMode();
        String pending = before == null ? null : before.getPendingSourceMode();
        CenterSource saved = centers.update(center, mode);
        AuditDetail detail = AuditDetail.builder()
                .change("Source", label(current), label(saved.getSourceMode()))
                .change("Pending source", label(pending), label(saved.getPendingSourceMode()))
                .build();
        if (detail != null) {
            audits.recordCurrent(
                    AuditObject.centerSource(saved.getCenter()),
                    before == null ? AuditAction.CREATE : AuditAction.UPDATE,
                    detail);
        }
        return saved;
    }

    /**
     * @param center GBS center whose pending source is ready
     * @return changes, with at most {@link #PAGE_ROWS} rows per section
     */
    @Transactional(readOnly = true)
    public Preview preview(String center) {
        Preview full = build(centers.requireReady(center));
        return new Preview(
                full.center(), full.mode(), full.pendingMode(), full.token(), full.currentFiles(),
                full.pendingFiles(), full.newPeople(),
                full.sections().stream()
                        .map(section -> new SectionView(
                                section.key(), section.title(), section.note(), section.columns(),
                                section.rows().stream().limit(PAGE_ROWS).toList(),
                                section.total(), section.attention()))
                        .toList());
    }

    /**
     * @param center GBS center whose pending source is ready
     * @return workbook with a summary sheet and one sheet per section
     */
    @Transactional(readOnly = true)
    public byte[] export(String center) {
        Preview full = build(centers.requireReady(center));
        try (Workbook workbook = new XSSFWorkbook()) {
            List<List<String>> summary = new ArrayList<>();
            summary.add(List.of("Center", full.center(), ""));
            summary.add(List.of("Current source", label(full.mode()), files(full.currentFiles())));
            summary.add(List.of("New source", label(full.pendingMode()), files(full.pendingFiles())));
            summary.add(List.of("New people", String.valueOf(full.newPeople()), ""));
            full.sections().forEach(section -> summary.add(List.of(
                    section.title(), String.valueOf(section.total()), section.attention() + " need attention")));
            ExcelSheets.writeSheet(workbook, "Summary", List.of("Item", "Value", "Detail"), summary);
            full.sections().forEach(section -> ExcelSheets.writeSheet(
                    workbook,
                    section.title().substring(0, Math.min(31, section.title().length())),
                    section.columns(),
                    section.rows()));
            return ExcelSheets.bytes(workbook);
        } catch (IOException ex) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY, "excel-export-failed", "Unable to export Excel.");
        }
    }

    /**
     * Moves the Center onto its pending source and rebuilds the configured seats in one
     * transaction. A new import after the preview is rejected, so an ADMIN never confirms
     * changes that were not shown.
     *
     * @param center GBS center
     * @param token token of the preview being confirmed
     * @param actor who confirmed
     * @return saved row
     */
    @Transactional
    public CenterSource confirm(String center, String token, String actor) {
        CenterSource row = centers.requireReady(center);
        if (!token(files(row.getCenter(), row.getPendingSourceMode())).equals(token)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "source-switch-preview-outdated",
                    "New data was imported after this preview. Review it again before you switch.");
        }
        String previous = row.getSourceMode();
        CenterSource saved = centers.completeSwitch(row.getCenter());
        seats.rebuildAfterSwitch(saved.getCenter());
        audits.recordCurrent(
                AuditObject.centerSource(saved.getCenter()),
                AuditAction.UPDATE,
                AuditDetail.builder()
                        .change("Source", label(previous), label(saved.getSourceMode()))
                        .note("Switch confirmed.")
                        .build());
        log.info("Center source switched: center={} from={} to={} actor={}",
                saved.getCenter(), previous, saved.getSourceMode(), actor);
        return saved;
    }

    private Preview build(CenterSource row) {
        String center = row.getCenter();
        List<SourceSnapshot> currentFiles = files(center, row.getSourceMode());
        List<SourceSnapshot> pendingFiles = files(center, row.getPendingSourceMode());
        SourceSwitchImpact impact = new SourceSwitchImpact(
                view(center, row.getSourceMode(), currentFiles),
                view(center, row.getPendingSourceMode(), pendingFiles));
        return new Preview(
                center,
                row.getSourceMode(),
                row.getPendingSourceMode(),
                token(pendingFiles),
                currentFiles.stream().map(FileView::from).toList(),
                pendingFiles.stream().map(FileView::from).toList(),
                impact.newPeople(),
                impact.sections(work(center)).stream().map(SectionView::from).toList());
    }

    private SourceView view(String center, String mode, List<SourceSnapshot> files) {
        boolean myHr = CenterSource.MYHR_SKPI.equals(mode);
        UUID org = idOf(files, myHr ? "MYHR" : "DAILY");
        UUID kpi = idOf(files, myHr ? "SHARED_KPI" : "MONTHLY");
        List<ProcessScope> processes = data.processes(kpi, center);
        List<Scope> scopes = myHr
                ? processes.stream().map(item -> new Scope(null, item.getPl3Code())).toList()
                : data.supervisorProcesses(kpi, center).stream()
                        .map(item -> new Scope(item.getSupervisorPositionId(), item.getPl3Code()))
                        .toList();
        List<Hc> hc = myHr
                ? data.centerHc(kpi, center).stream()
                        .map(item -> new Hc(null, item.getPl3Code(),
                                new Line(item.getCarrier(), item.getSite(), item.getCustomerCountry()), item.getHc()))
                        .toList()
                : data.supervisorHc(kpi, center).stream()
                        .map(item -> new Hc(item.getSupervisorPositionId(), item.getPl3Code(),
                                new Line(item.getCarrier(), item.getSite(), item.getCustomerCountry()), item.getHc()))
                        .toList();
        return new SourceView(
                center,
                myHr,
                data.people(org, center),
                data.seats(org),
                myHr ? List.of() : data.reportedDomainHeads(org),
                data.positions(org),
                data.parents(org).stream()
                        .map(item -> new Edge(item.getPositionId(), item.getRoleType(), item.getParentPositionId()))
                        .toList(),
                scopes,
                processes.stream().map(ProcessScope::getDomain).filter(Objects::nonNull)
                        .filter(domain -> !domain.isBlank()).collect(Collectors.toSet()),
                hc);
    }

    private Work work(String center) {
        List<Assignment> assignments = new ArrayList<>();
        lths.findById(center)
                .filter(row -> row.getPositionId() != null && !row.getPositionId().isBlank())
                .ifPresent(row -> assignments.add(new Assignment(null, row.getPositionId().trim())));
        domainHeads.findByKeyCenterOrderBySortOrderAsc(center).stream()
                .filter(row -> row.getPositionId() != null && !row.getPositionId().isBlank())
                .forEach(row -> assignments.add(new Assignment(row.getDomain(), row.getPositionId().trim())));
        return new Work(
                data.toolkits(center).stream().map(SourceSwitchService::toolkit).toList(),
                exercises(center),
                delegations.findByStatusInAndSubjectPositionIdIsNotNull(
                                List.of(DelegationStatus.PENDING, DelegationStatus.ACTIVE)).stream()
                        .map(row -> new DelegationItem(
                                row.getSubjectPositionId(), row.roleSet(),
                                row.getDelegatorName() == null ? row.getDelegatorCcgid() : row.getDelegatorName(),
                                row.getDelegateCcgid(),
                                row.getDelegateName() == null ? row.getDelegateCcgid() : row.getDelegateName()))
                        .toList(),
                assignments);
    }

    private static ToolkitItem toolkit(Toolkit row) {
        return new ToolkitItem(
                row.getName(), row.isEnabled(), row.getSupervisorPositionId(), row.getPrimaryPl3Code(),
                row.getPl3Name(),
                row.getSharedKpiSelections().stream()
                        .filter(item -> !item.isDeleted())
                        .map(item -> new Line(item.getCarrier(), item.getSite(), item.getCustomerCountry()))
                        .toList());
    }

    private List<ExerciseItem> exercises(String center) {
        List<RstExercise> rows = data.exercises(center);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, ProcessInstance> processes = workflows
                .findByExerciseIdIn(rows.stream().map(RstExercise::getId).toList()).stream()
                .collect(Collectors.toMap(
                        ProcessInstance::getExerciseId, Function.identity(), (first, ignored) -> first));
        List<ExerciseItem> items = new ArrayList<>();
        for (RstExercise row : rows) {
            ProcessInstance process = processes.get(row.getId());
            if (ExerciseLifecycle.isApproved(process)) {
                continue;
            }
            ProcessTask waiting = ExerciseLifecycle.isUnderReview(process)
                    ? process.findCurrentPendingTask().orElse(null)
                    : null;
            TaskActor actor = waiting == null ? null : waiting.findAnyPendingActor().orElse(null);
            ExerciseToolkitSnapshot frozen = row.getToolkitSnapshot();
            items.add(new ExerciseItem(
                    row.getExerciseCode(), frozen.getToolkitName(), row.getOwnerCcgid(),
                    frozen.getSupervisorPositionId(), frozen.getDomain(),
                    waiting == null ? null : waiting.getNode().name(),
                    actor == null ? null : actor.getPositionId() == null ? actor.getCcgid() : actor.getPositionId()));
        }
        return items;
    }

    private List<SourceSnapshot> files(String center, String mode) {
        boolean myHr = CenterSource.MYHR_SKPI.equals(mode);
        String scope = myHr ? "" : center;
        List<SourceSnapshot> found = new ArrayList<>();
        for (String kind : myHr ? List.of("MYHR", "SHARED_KPI") : List.of("DAILY", "MONTHLY")) {
            snapshots.findByKindAndStatusAndCenter(kind, "ACTIVE", scope).ifPresent(found::add);
        }
        return found;
    }

    private static UUID idOf(List<SourceSnapshot> files, String kind) {
        return files.stream()
                .filter(file -> kind.equals(file.getKind()))
                .map(SourceSnapshot::getId)
                .findFirst()
                .orElse(null);
    }

    private static String token(List<SourceSnapshot> files) {
        return files.stream().map(file -> file.getId().toString()).collect(Collectors.joining("."));
    }

    private static String files(List<FileView> files) {
        return files.stream()
                .map(file -> file.kind() + " " + (file.period() == null ? file.syncDate() : file.period()))
                .collect(Collectors.joining(", "));
    }

    private static String label(String mode) {
        if (mode == null) {
            return null;
        }
        return CenterSource.MYHR_SKPI.equals(mode) ? "MyHR + SKPI" : "Timesheet";
    }

    /**
     * @param center GBS center
     * @param mode current source
     * @param pendingMode source after the switch
     * @param token identifies the previewed files; sent back to confirm
     * @param currentFiles files read today
     * @param pendingFiles files read after the switch
     * @param newPeople people who are only in the new source
     * @param sections changes by topic
     */
    public record Preview(
            String center,
            String mode,
            String pendingMode,
            String token,
            List<FileView> currentFiles,
            List<FileView> pendingFiles,
            int newPeople,
            List<SectionView> sections) {
    }

    public record FileView(String kind, LocalDate syncDate, String period) {
        static FileView from(SourceSnapshot row) {
            return new FileView(row.getKind(), row.getSyncDate(), row.getPeriod());
        }
    }

    /**
     * @param total rows before the page limit
     * @param attention problems the switch creates
     */
    public record SectionView(
            String key,
            String title,
            String note,
            List<String> columns,
            List<List<String>> rows,
            int total,
            int attention) {
        static SectionView from(Section section) {
            return new SectionView(
                    section.key(), section.title(), section.note(), section.columns(), section.rows(),
                    section.rows().size(), section.attention());
        }
    }
}
