package com.cmacgm.gbs.rst.api.exercise.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.ExerciseTeamSetup;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.SupportWorkloadMath;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseProductionSupportItemRepository;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseTeamSetupRepository;
import com.cmacgm.gbs.rst.api.audit.api.dto.AuditActorView;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.delegation.application.PositionCoverage;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.common.time.CenterDates;
import com.cmacgm.gbs.rst.api.common.time.MonthKeys;
import com.cmacgm.gbs.rst.api.exercise.api.dto.CommittedResultsStatus;
import com.cmacgm.gbs.rst.api.exercise.api.dto.CreateExerciseRequest;
import com.cmacgm.gbs.rst.api.exercise.api.dto.CreateExerciseResult;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseKpiView;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseListQuery;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseListView;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseResponse;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseReviewerOption;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseSnapshot;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseSubtaskView;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseToolkitView;
import com.cmacgm.gbs.rst.api.exercise.api.dto.UpdateExercisePeriodsRequest;
import com.cmacgm.gbs.rst.api.exercise.api.dto.UpdateExercisePeriodsResult;
import com.cmacgm.gbs.rst.api.exercise.api.dto.UpdateSlotPeriodRequest;
import com.cmacgm.gbs.rst.api.exercise.api.dto.UpdateTmsPeriodRequest;
import com.cmacgm.gbs.rst.api.exercise.api.dto.UpdateSlotPeriodResult;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.SlotVolumeView;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.ExerciseVolumeSlotInput;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseSharedKpiLine;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseToolkitSnapshot;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.governance.application.CommaTokens;
import com.cmacgm.gbs.rst.api.exercise.associateddata.application.WorkingDaysService;
import com.cmacgm.gbs.rst.api.exercise.scenario.application.ResultClearScope;
import com.cmacgm.gbs.rst.api.exercise.scenario.application.ScenarioCommitService;
import com.cmacgm.gbs.rst.api.exercise.scenario.application.sizing.SizingMath;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.Scenario;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.ScenarioRepository;
import com.cmacgm.gbs.rst.api.timesheet.api.dto.TimesheetAlignmentView;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetAlignment;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.toolkit.persistence.ToolkitRepository;
import com.cmacgm.gbs.rst.api.workflow.application.WorkflowRouter;
import com.cmacgm.gbs.rst.api.workflow.approval.application.ApprovalActorResolver;
import com.cmacgm.gbs.rst.api.workflow.domain.ExerciseLifecycle;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessInstance;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessTask;
import com.cmacgm.gbs.rst.api.workflow.domain.TaskActor;
import com.cmacgm.gbs.rst.api.workflow.domain.TaskNode;
import com.cmacgm.gbs.rst.api.workflow.domain.WorkflowAging;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Supervisor Exercise application service: create with empty AD shells, list, detail, soft-delete.
 */
@Service
public class ExerciseService {

    private final RstExerciseRepository exercises;
    private final ExerciseAccess access;
    private final ToolkitRepository toolkits;
    private final WorkforceRead workforce;
    private final SourceSnapshotRepository syncRuns;
    private final ExerciseTeamSetupRepository teamSetups;
    private final ExerciseInitializationService initialization;
    private final WorkingDaysService workingDaysService;
    private final ScenarioRepository scenarios;
    private final ScenarioCommitService scenarioCommits;
    private final ExerciseProductionSupportItemRepository supportItems;
    private final ProcessInstanceRepository workflows;
    private final WorkflowRouter workflowRouter;
    private final AuditRecorder audits;
    private final ApprovalActorResolver actors;
    private final PositionCoverage coverage;
    private final Clock clock;

    /**
     * Creates the Exercise service.
     */
    public ExerciseService(
            RstExerciseRepository exercises,
            ExerciseAccess access,
            ToolkitRepository toolkits,
            WorkforceRead workforce,
            SourceSnapshotRepository syncRuns,
            ExerciseTeamSetupRepository teamSetups,
            ExerciseInitializationService initialization,
            WorkingDaysService workingDaysService,
            ScenarioRepository scenarios,
            ScenarioCommitService scenarioCommits,
            ExerciseProductionSupportItemRepository supportItems,
            ProcessInstanceRepository workflows,
            WorkflowRouter workflowRouter,
            AuditRecorder audits,
            ApprovalActorResolver actors,
            PositionCoverage coverage,
            Clock clock) {
        this.exercises = exercises;
        this.access = access;
        this.toolkits = toolkits;
        this.workforce = workforce;
        this.syncRuns = syncRuns;
        this.teamSetups = teamSetups;
        this.initialization = initialization;
        this.workingDaysService = workingDaysService;
        this.scenarios = scenarios;
        this.scenarioCommits = scenarioCommits;
        this.supportItems = supportItems;
        this.workflows = workflows;
        this.workflowRouter = workflowRouter;
        this.audits = audits;
        this.actors = actors;
        this.coverage = coverage;
        this.clock = clock;
    }

    /**
     * Creates an Exercise, freezes Toolkit/KPI snapshots, and seeds Associated Data
     * from Toolkit latest state (Team Setup, Support, and holidays).
     * Does not start a workflow instance; that happens on the first Submit.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param request create payload
     * @return created Exercise response with initialization notices
     */
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public CreateExerciseResult create(String ownerCcgid, CreateExerciseRequest request) {
        // Resolve under repeatable-read so an ACTIVE switch cannot mix snapshots.
        validateSizingMonth(request.sizingMonth());
        String covered = coverage.positionId("SUPERVISOR");
        ExerciseFreeze freeze = ExerciseFreeze.resolve(
                toolkits, workforce, ownerCcgid, request.toolkitId(), covered);
        String storedOwner = coverage.coveringVacant("SUPERVISOR") ? covered : ownerCcgid;

        Instant now = clock.instant();
        UUID exerciseId = UUID.randomUUID();
        String code = "EX-" + LocalDate.now(clock).format(DateTimeFormatter.BASIC_ISO_DATE)
                + "-" + exerciseId.toString().substring(0, 8).toUpperCase(Locale.ROOT);

        RstExercise exercise = RstExercise.create(
                exerciseId,
                code,
                freeze.toolkit().getId(),
                storedOwner,
                MonthKeys.parseMonthStart(request.sizingMonth()),
                null,
                null,
                null,
                null,
                now);
        freeze.applyTo(exercise, now);
        exercise = exercises.saveAndFlush(exercise);
        exercise.setLatestAuditEventId(
                audits.record(
                                AuditObject.exercise(exercise),
                                AuditAction.CREATE,
                                "SUPERVISOR",
                                AuditDetail.builder()
                                        .change("Toolkit", null, freeze.toolkit().getName())
                                        .change("Sizing Month", null, request.sizingMonth())
                                        .build())
                        .getId());
        exercises.save(exercise);
        teamSetups.save(ExerciseTeamSetup.emptyShell(exerciseId, storedOwner, now));
        List<String> notices = new ArrayList<>(initialization.initialize(exercise, storedOwner));
        // initialize() may clear the persistence context via bulk @Modifying ops.
        RstExercise reloaded = access.requireOwned(ownerCcgid, exerciseId);
        return new CreateExerciseResult(toResponse(reloaded, null, null), notices);
    }

    /**
     * Lists non-deleted Exercises owned by the Supervisor, applying list filters on the server.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param query tab and field filters
     * @param page 1-based page
     * @param pageSize page size
     * @return one page of filtered rows and filter options for the current tab
     */
    @Transactional(readOnly = true)
    public ExerciseListView list(
            String ownerCcgid, ExerciseListQuery query, int page, int pageSize, String sort, String direction) {
        List<RstExercise> owned = access.listOwned(ownerCcgid);
        Map<UUID, ProcessInstance> processes = processesOf(owned);
        Set<String> tabStatuses = tabStatuses(query.tab());
        List<RstExercise> inTab = owned.stream()
                .filter(item -> tabStatuses.contains(
                        ExerciseLifecycle.workflowStatus(processes.get(item.getId()))))
                .toList();
        Map<UUID, ReviewProgress> progress = reviewProgressFor(inTab, processes);
        Map<UUID, AuditActorView> created = audits.createdBy(
                AuditEntityType.EXERCISE, inTab.stream().map(RstExercise::getId).toList());
        Map<UUID, AuditActorView> updated = audits.actors(
                inTab.stream().map(RstExercise::getLatestAuditEventId).toList());
        List<ExerciseResponse> source = inTab.stream()
                .map(item -> toResponse(
                        item,
                        progress.get(item.getId()),
                        processes.get(item.getId()),
                        created.get(item.getId()),
                        item.getLatestAuditEventId() == null
                                ? null
                                : updated.get(item.getLatestAuditEventId())))
                .toList();
        List<ExerciseResponse> items = source.stream()
                .filter(item -> matches(item, query))
                .toList();
        PageResponse<ExerciseResponse> paged = PageResponse.ofList(
                ExerciseListSort.order(items, sort, direction), page, pageSize);
        return new ExerciseListView(
                paged.items(),
                paged.page(),
                paged.pageSize(),
                paged.total(),
                paged.totalPages(),
                distinctNames(source, item -> item.snapshot().toolkit().name()),
                distinctNames(source, item -> item.snapshot().toolkit().pl3Name()),
                distinctNames(source, item -> item.snapshot().toolkit().center()),
                distinctNames(source, item -> item.snapshot().toolkit().domain()),
                distinctKpiNames(source, ExerciseKpiView::carrier),
                distinctKpiNames(source, ExerciseKpiView::site),
                CommaTokens.distinctSorted(kpiRaw(source, ExerciseKpiView::customerCountry)),
                reviewerOptions(progress));
    }

    /**
     * Returns Exercise detail including Official/submit flags.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param exerciseId Exercise id
     * @return Exercise response
     */
    @Transactional(readOnly = true)
    public ExerciseResponse detail(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = access.requireReadable(ownerCcgid, exerciseId);
        ProcessInstance process = processOf(exercise.getId());
        Map<UUID, ProcessInstance> processes = new HashMap<>();
        if (process != null) {
            processes.put(exercise.getId(), process);
        }
        return toResponse(
                exercise,
                reviewProgressFor(List.of(exercise), processes).get(exercise.getId()),
                process);
    }

    private void stampUpdate(RstExercise exercise, AuditDetail detail) {
        exercise.setLatestAuditEventId(
                audits.record(AuditObject.exercise(exercise), AuditAction.UPDATE, "SUPERVISOR", detail).getId());
        exercises.saveAndFlush(exercise);
    }

    private static String period(LocalDate from, LocalDate to) {
        return from == null || to == null ? null : from + " to " + to;
    }

    private static String slotPeriod(LocalDate start, Short weeks) {
        return start == null || weeks == null ? null : start + ", " + weeks + (weeks == 1 ? " week" : " weeks");
    }

    /**
     * Soft-deletes an unsubmitted Exercise.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param exerciseId Exercise id
     */
    @Transactional
    public void softDelete(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = access.requireOwned(ownerCcgid, exerciseId);
        ProcessInstance process = processOf(exercise.getId());
        if (!ExerciseLifecycle.canDelete(process)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "exercise-not-deletable",
                    "The Exercise can be deleted only while it is unsubmitted or returned.");
        }
        exercise.softDelete();
        exercise.setLatestAuditEventId(
                audits.record(AuditObject.exercise(exercise), AuditAction.DELETE, "SUPERVISOR", null).getId());
        exercises.save(exercise);
        if (process != null) {
            process.closeAfterExerciseDeleted();
            workflows.save(process);
        }
    }

    /**
     * Updates Sizing Month on an editable Exercise.
     *
     * <p>A changed month resets Monthly / Daily Volume from the current Toolkit, clears
     * saved forecast and simulation results, and drops Official.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param exerciseId Exercise id
     * @param request period payload
     * @return updated Exercise and notices
     */
    @Transactional
    public UpdateExercisePeriodsResult updatePeriods(
            String ownerCcgid, UUID exerciseId, UpdateExercisePeriodsRequest request) {
        validateSizingMonth(request.sizingMonth());
        RstExercise exercise = access.requireOwned(ownerCcgid, exerciseId);
        if (!ExerciseLifecycle.canEdit(processOf(exercise.getId()))) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "exercise-not-editable",
                    "Exercise periods can only be changed during Supervisor Sizing.");
        }
        boolean sizingChanged = !MonthKeys.parseMonthStart(request.sizingMonth())
                .equals(exercise.getSizingMonth());
        AuditDetail.Builder detail = AuditDetail.builder().change(
                "Sizing Month", MonthKeys.formatYearMonth(exercise.getSizingMonth()), request.sizingMonth());
        exercise.updatePeriods(MonthKeys.parseMonthStart(request.sizingMonth()));
        exercises.saveAndFlush(exercise);

        List<String> notices = new ArrayList<>();
        if (sizingChanged) {
            initialization.replaceTrainVolumeGridsFromToolkit(exercise, ownerCcgid);
            notices.add(
                    "Monthly and Daily Volume were reset from the current Toolkit for the new Sizing Month. "
                            + "Volume edits on this Exercise were discarded.");
            int cleared = scenarioCommits.clearResults(exerciseId, ResultClearScope.ALL);
            if (cleared > 0) {
                notices.add(ResultClearScope.ALL.notice(cleared));
            }
        }
        // Volume sync may run bulk @Modifying deletes that clear the
        // persistence context; reload before mapping lazy Subtasks / Shared KPI lines.
        RstExercise reloaded = access.requireOwned(ownerCcgid, exerciseId);
        if (sizingChanged && reloaded.hasOfficialScenario()) {
            reloaded.clearOfficialScenario();
            exercises.saveAndFlush(reloaded);
            notices.add(
                    "Official scenario was cleared. Re-run simulation and set Official again before Submit.");
        }
        if (sizingChanged) {
            notices.forEach(detail::note);
            stampUpdate(reloaded, detail.build());
        }
        return new UpdateExercisePeriodsResult(
                toResponse(reloaded, null, processOf(reloaded.getId())), notices);
    }

    /**
     * Sets TMS Period, links COMPLETED sessions, and refreshes the SYSTEM Cycle Time baseline.
     */
    @Transactional
    public UpdateExercisePeriodsResult updateTmsPeriod(
            String ownerCcgid, UUID exerciseId, UpdateTmsPeriodRequest request) {
        validateTmsPeriod(request.tmsFrom(), request.tmsTo());
        RstExercise exercise = access.requireOwned(ownerCcgid, exerciseId);
        if (!ExerciseLifecycle.canEdit(processOf(exercise.getId()))) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "exercise-not-editable",
                    "TMS period can only be changed during Supervisor Sizing.");
        }
        boolean tmsChanged = !request.tmsFrom().equals(exercise.getTmsFrom())
                || !request.tmsTo().equals(exercise.getTmsTo());
        AuditDetail.Builder detail = AuditDetail.builder().change(
                "TMS Period",
                period(exercise.getTmsFrom(), exercise.getTmsTo()),
                period(request.tmsFrom(), request.tmsTo()));
        exercise.updateTmsPeriod(request.tmsFrom(), request.tmsTo());
        exercises.saveAndFlush(exercise);

        List<String> notices = new ArrayList<>();
        notices.add(initialization.syncTmsPopulation(exercise, ownerCcgid, true));
        if (tmsChanged) {
            int cleared = scenarioCommits.clearResults(exerciseId, ResultClearScope.ALL);
            if (cleared > 0) {
                notices.add(ResultClearScope.ALL.notice(cleared));
            }
        }
        RstExercise reloaded = access.requireOwned(ownerCcgid, exerciseId);
        notices.forEach(detail::note);
        stampUpdate(reloaded, detail.build());
        return new UpdateExercisePeriodsResult(
                toResponse(reloaded, null, processOf(reloaded.getId())), notices);
    }

    /**
     * Clears TMS Period, unlinks sessions, and drops the SYSTEM Cycle Time baseline.
     */
    @Transactional
    public UpdateExercisePeriodsResult clearTmsPeriod(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = access.requireOwned(ownerCcgid, exerciseId);
        if (!ExerciseLifecycle.canEdit(processOf(exercise.getId()))) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "exercise-not-editable",
                    "TMS period can only be changed during Supervisor Sizing.");
        }
        boolean hadPeriod = exercise.hasTmsPeriod();
        AuditDetail.Builder detail = AuditDetail.builder().change(
                "TMS Period", period(exercise.getTmsFrom(), exercise.getTmsTo()), null);
        exercise.clearTmsPeriod();
        exercises.saveAndFlush(exercise);

        List<String> notices = new ArrayList<>();
        notices.add(initialization.clearTmsPopulation(exercise));
        if (hadPeriod) {
            int cleared = scenarioCommits.clearResults(exerciseId, ResultClearScope.ALL);
            if (cleared > 0) {
                notices.add(ResultClearScope.ALL.notice(cleared));
            }
        }
        RstExercise reloaded = access.requireOwned(ownerCcgid, exerciseId);
        notices.forEach(detail::note);
        stampUpdate(reloaded, detail.build());
        return new UpdateExercisePeriodsResult(
                toResponse(reloaded, null, processOf(reloaded.getId())), notices);
    }

    /**
     * Sets Slot Period, rebuilds an empty Per-slot grid, and clears Slot Simulation only.
     */
    @Transactional
    public UpdateSlotPeriodResult updateSlotPeriod(
            String ownerCcgid, UUID exerciseId, UpdateSlotPeriodRequest request) {
        RstExercise exercise = access.requireOwned(ownerCcgid, exerciseId);
        if (!ExerciseLifecycle.canEdit(processOf(exercise.getId()))) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "exercise-not-editable",
                    "Slot Period can only be changed during Supervisor Sizing.");
        }
        AuditDetail.Builder detail = AuditDetail.builder().change(
                "Slot Period",
                slotPeriod(exercise.getSlotStartDate(), exercise.getSlotWeeks()),
                slotPeriod(request.slotStartDate(), request.slotWeeks()));
        exercise.updateSlotPeriod(request.slotStartDate(), request.slotWeeks());
        exercises.saveAndFlush(exercise);
        List<ExerciseVolumeSlotInput> rows = initialization.replaceEmptySlotGrid(exercise, ownerCcgid);
        int cleared = scenarioCommits.clearSlotResultsForExercise(exerciseId);
        List<String> notices = new ArrayList<>();
        notices.add("Per-slot Volume grid generated for the selected Slot Period.");
        if (cleared > 0) {
            notices.add(ResultClearScope.SLOT.notice(cleared));
        }
        RstExercise reloaded = access.requireOwned(ownerCcgid, exerciseId);
        notices.forEach(detail::note);
        stampUpdate(reloaded, detail.build());
        List<SlotVolumeView> volumes = rows.stream()
                .map(row -> new SlotVolumeView(
                        row.getId(),
                        row.getSlotStartAt(),
                        row.getSlotEndAt(),
                        row.getActualVolume(),
                        row.getSourceType(),
                        row.getImportBatchId()))
                .toList();
        return new UpdateSlotPeriodResult(
                toResponse(reloaded, null, processOf(reloaded.getId())), volumes, notices);
    }

    /**
     * Clears Slot Period, deletes the Per-slot grid, and clears Slot Simulation only.
     */
    @Transactional
    public UpdateSlotPeriodResult clearSlotPeriod(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = access.requireOwned(ownerCcgid, exerciseId);
        if (!ExerciseLifecycle.canEdit(processOf(exercise.getId()))) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "exercise-not-editable",
                    "Slot Period can only be changed during Supervisor Sizing.");
        }
        AuditDetail.Builder detail = AuditDetail.builder().change(
                "Slot Period", slotPeriod(exercise.getSlotStartDate(), exercise.getSlotWeeks()), null);
        exercise.clearSlotPeriod();
        exercises.saveAndFlush(exercise);
        initialization.clearSlotGrid(exerciseId);
        int cleared = scenarioCommits.clearSlotResultsForExercise(exerciseId);
        List<String> notices = new ArrayList<>();
        notices.add("Slot Period cleared.");
        if (cleared > 0) {
            notices.add(ResultClearScope.SLOT.notice(cleared));
        }
        RstExercise reloaded = access.requireOwned(ownerCcgid, exerciseId);
        notices.stream().skip(1).forEach(detail::note);
        stampUpdate(reloaded, detail.build());
        return new UpdateSlotPeriodResult(
                toResponse(reloaded, null, processOf(reloaded.getId())), List.of(), notices);
    }

    /**
     * Returns how many scenarios still have results in the given scope.
     */
    @Transactional(readOnly = true)
    public CommittedResultsStatus committedResults(
            String ownerCcgid, UUID exerciseId, ResultClearScope scope) {
        access.requireOwned(ownerCcgid, exerciseId);
        ResultClearScope resolved = scope == null ? ResultClearScope.ALL : scope;
        return new CommittedResultsStatus(scenarioCommits.countScenariosWithResults(exerciseId, resolved));
    }

    /**
     * Clears the forecast and simulation rows selected by {@code scope}.
     * Scenario inputs (name, Right Sizing HC, shifts, Official) are kept.
     */
    @Transactional
    public CommittedResultsStatus clearCommittedResults(
            String ownerCcgid, UUID exerciseId, ResultClearScope scope) {
        RstExercise exercise = access.requireOwned(ownerCcgid, exerciseId);
        access.requireEditable(exercise);
        ResultClearScope resolved = scope == null ? ResultClearScope.ALL : scope;
        int cleared = scenarioCommits.clearResults(exerciseId, resolved);
        if (cleared > 0) {
            stampUpdate(
                    access.requireOwned(ownerCcgid, exerciseId), AuditDetail.ofNote(resolved.notice(cleared)));
        }
        return new CommittedResultsStatus(cleared);
    }

    private static void validateTmsPeriod(LocalDate tmsFrom, LocalDate tmsTo) {
        if (tmsFrom == null || tmsTo == null || tmsTo.isBefore(tmsFrom)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "invalid-tms-period",
                    "tmsTo cannot be before tmsFrom.");
        }
    }

    private static void validateSizingMonth(String sizingMonth) {
        if (sizingMonth == null || !sizingMonth.matches("^[0-9]{4}-(0[1-9]|1[0-2])$")) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "invalid-sizing-month",
                    "sizingMonth must be YYYY-MM.");
        }
    }

    private static Set<String> tabStatuses(String tab) {
        if ("ARCHIVED".equalsIgnoreCase(tab) || "VALIDATED".equalsIgnoreCase(tab)) {
            return Set.of("APPROVED");
        }
        return Set.of("IN_PROGRESS", "UNDER_REVIEW");
    }

    /**
     * Current-step filter. {@code SUPERVISOR} is display-only (no workflow instance yet,
     * or after Return). Review roles only match an open Under Review step.
     */
    private static boolean matchesReviewStage(ExerciseResponse item, String reviewStage) {
        if ("SUPERVISOR".equals(reviewStage)) {
            return "IN_PROGRESS".equals(item.workflowStatus());
        }
        return "UNDER_REVIEW".equals(item.workflowStatus())
                && reviewStage.equals(item.requiredRole());
    }

    private static boolean matches(ExerciseResponse item, ExerciseListQuery query) {
        if (hasText(query.exerciseCode())) {
            String code = item.exerciseCode() == null ? "" : item.exerciseCode();
            if (!code.toLowerCase(Locale.ROOT)
                    .contains(query.exerciseCode().trim().toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        if (hasText(query.toolkitName()) && !query.toolkitName().equals(item.snapshot().toolkit().name())) {
            return false;
        }
        if (hasText(query.center()) && !query.center().equals(item.snapshot().toolkit().center())) {
            return false;
        }
        if (hasText(query.domain()) && !query.domain().equals(item.snapshot().toolkit().domain())) {
            return false;
        }
        if (hasText(query.pl3Name()) && !query.pl3Name().equals(item.snapshot().toolkit().pl3Name())) {
            return false;
        }
        if (hasText(query.carrier())
                && kpiValues(item).stream().map(ExerciseKpiView::carrier).noneMatch(query.carrier()::equals)) {
            return false;
        }
        if (hasText(query.site())
                && kpiValues(item).stream().map(ExerciseKpiView::site).noneMatch(query.site()::equals)) {
            return false;
        }
        if (hasText(query.customerCountry())
                && kpiValues(item).stream()
                        .noneMatch(kpi -> CommaTokens.contains(kpi.customerCountry(), query.customerCountry()))) {
            return false;
        }
        if (hasText(query.workflowStatus()) && !query.workflowStatus().equals(item.workflowStatus())) {
            return false;
        }
        if (hasText(query.reviewStage()) && !matchesReviewStage(item, query.reviewStage())) {
            return false;
        }
        if (hasText(query.handler()) && !query.handler().equals(item.currentReviewer())) {
            return false;
        }
        if ("ASSIGNED".equalsIgnoreCase(query.officialScenario()) && item.officialScenarioId() == null) {
            return false;
        }
        if ("UNASSIGNED".equalsIgnoreCase(query.officialScenario()) && item.officialScenarioId() != null) {
            return false;
        }
        if (hasText(query.sizingMonth()) && !query.sizingMonth().trim().equals(item.sizingMonth())) {
            return false;
        }
        String center = item.snapshot().toolkit().center();
        LocalDate created = CenterDates.dateOf(item.createdAt(), center);
        if (query.createdFrom() != null
                && (created == null || created.isBefore(query.createdFrom()))) {
            return false;
        }
        if (query.createdTo() != null
                && (created == null || created.isAfter(query.createdTo()))) {
            return false;
        }
        LocalDate submitted = CenterDates.dateOf(item.submittedAt(), center);
        if (query.submittedFrom() != null
                && (submitted == null || submitted.isBefore(query.submittedFrom()))) {
            return false;
        }
        if (query.submittedTo() != null
                && (submitted == null || submitted.isAfter(query.submittedTo()))) {
            return false;
        }
        LocalDate archived = CenterDates.dateOf(item.archivedAt(), center);
        if (query.archivedFrom() != null
                && (archived == null || archived.isBefore(query.archivedFrom()))) {
            return false;
        }
        if (query.archivedTo() != null
                && (archived == null || archived.isAfter(query.archivedTo()))) {
            return false;
        }
        return true;
    }

    private static List<String> distinctNames(
            List<ExerciseResponse> items, Function<ExerciseResponse, String> getter) {
        return items.stream()
                .map(getter)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .sorted()
                .toList();
    }

    private static List<String> distinctKpiNames(
            List<ExerciseResponse> items, Function<ExerciseKpiView, String> getter) {
        return items.stream()
                .flatMap(item -> kpiValues(item).stream())
                .map(getter)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .sorted()
                .toList();
    }

    private static List<String> kpiRaw(
            List<ExerciseResponse> items, Function<ExerciseKpiView, String> getter) {
        return items.stream()
                .flatMap(item -> kpiValues(item).stream())
                .map(getter)
                .toList();
    }

    private static List<ExerciseKpiView> kpiValues(ExerciseResponse item) {
        if (item.snapshot() == null || item.snapshot().sharedKpis() == null) {
            return List.of();
        }
        return item.snapshot().sharedKpis();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private ExerciseResponse toResponse(
            RstExercise exercise, ReviewProgress progress, ProcessInstance process) {
        return toResponse(
                exercise,
                progress,
                process,
                audits.createdBy(AuditEntityType.EXERCISE, exercise.getId()),
                audits.actor(exercise.getLatestAuditEventId()));
    }

    private ExerciseResponse toResponse(
            RstExercise exercise,
            ReviewProgress progress,
            ProcessInstance process,
            AuditActorView createdBy,
            AuditActorView updatedBy) {
        ExerciseToolkitSnapshot snapshot = exercise.getToolkitSnapshot();
        if (snapshot == null) {
            throw notFound("exercise-not-found", "The Exercise was not found.");
        }
        LocalDate syncDate = syncRuns.findById(snapshot.getSourceSnapshotId())
                .map(run -> run.getSyncDate())
                .orElseThrow(() -> notFound("exercise-not-found", "The Exercise was not found."));
        var toolkitView = new ExerciseToolkitView(
                snapshot.getSourceToolkitId(),
                snapshot.getToolkitName(),
                snapshot.getCenter(),
                snapshot.getDomain(),
                snapshot.getPl1(),
                snapshot.getPl2(),
                snapshot.getPl3Code(),
                snapshot.getPl3Name(),
                snapshot.isCombineSubtasksTime(),
                snapshot.getSourceToolkitVersion());
        TimesheetAlignmentView alignment = ExerciseLifecycle.isArchived(process)
                ? null
                : align(exercise, snapshot);
        var subtasks = exercise.getSubtasks().stream()
                .map(item -> new ExerciseSubtaskView(
                        item.getId(),
                        item.getSourceToolkitSubtaskId(),
                        item.getName(),
                        item.getDescription(),
                        item.getDisplayOrder(),
                        false))
                .toList();
        var kpis = exercise.getSharedKpiLines().stream()
                .map(item -> new ExerciseKpiView(
                        item.getId(),
                        item.getToolkitSharedKpiSelectionId(),
                        item.getCarrier(),
                        item.getSite(),
                        item.getCustomerCountry(),
                        item.getDeliveryHc(),
                        alignment == null
                                || !alignment.lineMissing(
                                        item.getCarrier(), item.getSite(), item.getCustomerCountry())))
                .toList();
        BigDecimal deliveryHc = deliveryHc(exercise);
        ExerciseTeamSetup setup = teamSetups.findById(exercise.getId()).orElse(null);
        BigDecimal actualHc = SizingMath.actualHeadcount(setup == null ? null : setup.totalAgents());
        BigDecimal rightSizingHc = rightSizingHc(exercise.getOfficialScenarioId());
        BigDecimal productionSupport = productionSupport(exercise.getId(), setup);
        BigDecimal capacityCreation = rightSizingHc == null
                ? null
                : SizingMath.capacityCreation(actualHc, rightSizingHc, productionSupport);
        Integer agingDays = null;
        if (ExerciseLifecycle.isUnderReview(process)) {
            Instant agingFrom = progress != null && progress.agingFrom() != null
                    ? progress.agingFrom()
                    : exercise.getSubmittedAt();
            agingDays = agingFrom == null
                    ? null
                    : CenterDates.daysBetween(agingFrom, clock.instant(), snapshot.getCenter());
        }
        Instant archivedAt = archivedAt(exercise, process);
        return new ExerciseResponse(
                exercise.getId(),
                exercise.getExerciseCode(),
                snapshot.getSourceToolkitId(),
                MonthKeys.formatYearMonth(exercise.getSizingMonth()),
                exercise.getSlotStartDate(),
                exercise.getSlotWeeks(),
                exercise.getTmsFrom(),
                exercise.getTmsTo(),
                ExerciseLifecycle.workflowStatus(process),
                ExerciseLifecycle.submissionStatus(process),
                exercise.getOfficialScenarioId(),
                exercise.getSubmittedAt(),
                ExerciseLifecycle.canDelete(process),
                ExerciseLifecycle.canSubmit(exercise.hasOfficialScenario(), process),
                ExerciseLifecycle.canEdit(process),
                exercise.getVersion(),
                exercise.getCreatedAt(),
                progress == null ? null : progress.currentStep(),
                progress == null ? null : progress.requiredRole(),
                progress == null ? null : progress.currentReviewer(),
                progress == null ? null : progress.lastDecisionComment(),
                deliveryHc,
                rightSizingHc,
                productionSupport,
                capacityCreation,
                agingDays,
                archivedAt,
                new ExerciseSnapshot(toolkitView, subtasks, kpis, syncDate),
                alignment,
                createdBy,
                updatedBy,
                progress == null ? null : progress.currentReviewerBy());
    }

    private TimesheetAlignmentView align(RstExercise exercise, ExerciseToolkitSnapshot snapshot) {
        List<TimesheetAlignment.Key> keys = exercise.getSharedKpiLines().stream()
                .map(item -> new TimesheetAlignment.Key(
                        item.getCarrier(), item.getSite(), item.getCustomerCountry()))
                .toList();
        return TimesheetAlignmentView.from(
                workforce.align(
                        snapshot.getCenter(), snapshot.getSupervisorPositionId(), snapshot.getPl3Code(), keys),
                workforce.sourceMode(snapshot.getCenter()));
    }

    private ProcessInstance processOf(UUID exerciseId) {
        return workflows.findByExerciseId(exerciseId).orElse(null);
    }

    private Map<UUID, ProcessInstance> processesOf(List<RstExercise> items) {
        if (items.isEmpty()) {
            return Map.of();
        }
        return workflows.findByExerciseIdIn(items.stream().map(RstExercise::getId).toList())
                .stream()
                .collect(Collectors.toMap(ProcessInstance::getExerciseId, Function.identity()));
    }

    private Map<UUID, ReviewProgress> reviewProgressFor(
            List<RstExercise> items, Map<UUID, ProcessInstance> processes) {
        List<RstExercise> tracked = items.stream()
                .filter(item -> processes.get(item.getId()) != null || item.getSubmittedAt() != null)
                .toList();
        if (tracked.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ProcessInstance> workflowByExercise = new HashMap<>();
        for (RstExercise exercise : tracked) {
            ProcessInstance workflow = processes.get(exercise.getId());
            if (workflow != null) {
                workflowByExercise.put(exercise.getId(), workflow);
            }
        }
        if (workflowByExercise.isEmpty()) {
            return Map.of();
        }
        Set<String> ccgids = new HashSet<>();
        workflowByExercise.values().forEach(workflow -> {
            workflow.findCurrentPendingTask()
                    .flatMap(ProcessTask::findAnyPendingActor)
                    .map(TaskActor::getCcgid)
                    .ifPresent(ccgids::add);
            workflow.getTasks().forEach(task -> task.getActors().forEach(actor -> {
                if (actor.getCcgid() != null) {
                    ccgids.add(actor.getCcgid());
                }
            }));
        });
        Map<String, OrgPerson> people = workforce.findActivePeopleByCcgids(ccgids);
        Map<UUID, ReviewProgress> result = new HashMap<>();
        for (RstExercise exercise : tracked) {
            ProcessInstance workflow = workflowByExercise.get(exercise.getId());
            if (workflow == null) {
                continue;
            }
            if ("RETURNED".equals(workflow.submissionStatus())) {
                TaskActor returned = WorkflowAging.lastReturn(workflow);
                if (returned == null) {
                    continue;
                }
                result.put(exercise.getId(), new ReviewProgress(
                        null,
                        null,
                        null,
                        returned.getComments(),
                        null,
                        null,
                        null,
                        null));
                continue;
            }
            if (!workflow.isAwaitingReview()) {
                continue;
            }
            ProcessTask ready = workflow.findCurrentPendingTask().orElse(null);
            TaskActor pending = ready == null ? null : ready.findAnyPendingActor().orElse(null);
            String role = ready != null
                    ? ready.getNode().roleCode()
                    : roleForStep(workflow.getCurrentStep());
            String positionId = pending == null ? null : pending.getPositionId();
            String reviewerCcgid = pending == null ? null : pending.getCcgid();
            OrgPerson person = personOf(people, reviewerCcgid);
            AuditActorView reviewerBy = ready == null || pending == null
                    ? null
                    : actors.forPosition(positionId, reviewerCcgid, Map.of());
            String reviewer = reviewerBy != null
                    ? firstNonBlank(
                            reviewerBy.subjectName(),
                            workflowRouter.occupantName(ready.getNode().roleCode(), positionId),
                            personName(person, reviewerCcgid))
                    : ready == null || pending == null
                    ? null
                    : firstNonBlank(
                            workflowRouter.occupantName(ready.getNode().roleCode(), positionId),
                            personName(person, reviewerCcgid));
            Instant agingFrom = WorkflowAging.currentStepStartedAt(workflow, exercise.getSubmittedAt());
            result.put(exercise.getId(), new ReviewProgress(
                    workflow.getCurrentStep(),
                    role,
                    reviewer,
                    null,
                    agingFrom,
                    reviewerCcgid,
                    emailOf(person),
                    reviewerBy));
        }
        return result;
    }

    private static List<ExerciseReviewerOption> reviewerOptions(Map<UUID, ReviewProgress> progress) {
        Map<String, ExerciseReviewerOption> unique = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (ReviewProgress item : progress.values()) {
            if (item == null || !hasText(item.currentReviewer())) {
                continue;
            }
            unique.putIfAbsent(
                    item.currentReviewer(),
                    new ExerciseReviewerOption(
                            item.currentReviewer(),
                            item.currentReviewerEmail(),
                            item.currentReviewerCcgid()));
        }
        return List.copyOf(unique.values());
    }

    private static OrgPerson personOf(Map<String, OrgPerson> people, String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            return null;
        }
        return people.get(ccgid.trim().toUpperCase(Locale.ROOT));
    }

    private static String personName(OrgPerson person, String ccgid) {
        if (person != null && person.getName() != null && !person.getName().isBlank()) {
            return person.getName();
        }
        return ccgid;
    }

    private static String emailOf(OrgPerson person) {
        if (person == null || person.getEmail() == null || person.getEmail().isBlank()) {
            return null;
        }
        return person.getEmail().trim();
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second;
    }

    private static String firstNonBlank(String first, String second, String third) {
        return firstNonBlank(firstNonBlank(first, second), third);
    }

    private static String roleForStep(Short step) {
        TaskNode node = TaskNode.reviewOf(step);
        return node == null ? null : node.roleCode();
    }

    private record ReviewProgress(
            Short currentStep,
            String requiredRole,
            String currentReviewer,
            String lastDecisionComment,
            Instant agingFrom,
            String currentReviewerCcgid,
            String currentReviewerEmail,
            AuditActorView currentReviewerBy) {
    }

    private BigDecimal deliveryHc(RstExercise exercise) {
        BigDecimal sum = BigDecimal.ZERO;
        for (ExerciseSharedKpiLine line : exercise.getSharedKpiLines()) {
            if (line.getDeliveryHc() != null) {
                sum = sum.add(line.getDeliveryHc());
            }
        }
        return sum;
    }

    private BigDecimal rightSizingHc(UUID scenarioId) {
        if (scenarioId == null) {
            return null;
        }
        Scenario scenario = scenarios.findById(scenarioId).orElse(null);
        if (scenario == null) {
            return null;
        }
        return scenario.getRightSizingHc();
    }

    private BigDecimal productionSupport(UUID exerciseId, ExerciseTeamSetup setup) {
        return SupportWorkloadMath.totalSupportFte(
                supportItems.findByExerciseIdAndDeletedFalseOrderByCategoryAscActivityAsc(exerciseId),
                setup,
                workingDaysService.workingDaysPerYear(exerciseId));
    }

    private static Instant archivedAt(RstExercise exercise, ProcessInstance process) {
        if (ExerciseLifecycle.isApproved(process)) {
            return exercise.getValidatedAt();
        }
        return null;
    }

    private static ApiException notFound(String code, String message) {
        return new ApiException(HttpStatus.NOT_FOUND, code, message);
    }
}
