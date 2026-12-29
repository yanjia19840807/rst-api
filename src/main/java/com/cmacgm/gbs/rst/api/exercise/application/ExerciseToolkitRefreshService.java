package com.cmacgm.gbs.rst.api.exercise.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.delegation.application.PositionCoverage;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseResponse;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ToolkitRefreshDiff;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ToolkitRefreshPreview;
import com.cmacgm.gbs.rst.api.exercise.api.dto.UpdateExercisePeriodsResult;
import com.cmacgm.gbs.rst.api.exercise.cycletime.application.SystemCycleTimeBaselineWriter;
import com.cmacgm.gbs.rst.api.exercise.cycletime.domain.CycleTimeBaseline;
import com.cmacgm.gbs.rst.api.exercise.cycletime.persistence.CycleTimeBaselineRepository;
import com.cmacgm.gbs.rst.api.exercise.cycletime.persistence.ExerciseTmsSessionRepository;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseSharedKpiLine;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseSubtask;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseToolkitSnapshot;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.exercise.scenario.application.ResultClearScope;
import com.cmacgm.gbs.rst.api.exercise.scenario.application.ScenarioCommitService;
import com.cmacgm.gbs.rst.api.toolkit.domain.Toolkit;
import com.cmacgm.gbs.rst.api.toolkit.domain.ToolkitSubtask;
import com.cmacgm.gbs.rst.api.toolkit.persistence.ToolkitRepository;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import com.cmacgm.gbs.rst.api.workflow.domain.ExerciseLifecycle;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Refreshes the frozen Toolkit snapshot on an editable Exercise.
 * Saved simulation results are cleared and Official is dropped.
 */
@Service
public class ExerciseToolkitRefreshService {

    private final ExerciseAccess access;
    private final ToolkitRepository toolkits;
    private final WorkforceRead workforce;
    private final PositionCoverage coverage;
    private final RstExerciseRepository exercises;
    private final ProcessInstanceRepository workflows;
    private final CycleTimeBaselineRepository baselines;
    private final ExerciseTmsSessionRepository exerciseTmsSessions;
    private final SystemCycleTimeBaselineWriter systemCycleTime;
    private final ScenarioCommitService scenarioCommits;
    private final ExerciseService exercisesService;
    private final AuditRecorder audits;
    private final Clock clock;

    public ExerciseToolkitRefreshService(
            ExerciseAccess access,
            ToolkitRepository toolkits,
            WorkforceRead workforce,
            PositionCoverage coverage,
            RstExerciseRepository exercises,
            ProcessInstanceRepository workflows,
            CycleTimeBaselineRepository baselines,
            ExerciseTmsSessionRepository exerciseTmsSessions,
            SystemCycleTimeBaselineWriter systemCycleTime,
            ScenarioCommitService scenarioCommits,
            ExerciseService exercisesService,
            AuditRecorder audits,
            Clock clock) {
        this.access = access;
        this.toolkits = toolkits;
        this.workforce = workforce;
        this.coverage = coverage;
        this.exercises = exercises;
        this.workflows = workflows;
        this.baselines = baselines;
        this.exerciseTmsSessions = exerciseTmsSessions;
        this.systemCycleTime = systemCycleTime;
        this.scenarioCommits = scenarioCommits;
        this.exercisesService = exercisesService;
        this.audits = audits;
        this.clock = clock;
    }

    /**
     * Compares the frozen snapshot with the current Toolkit without writing.
     */
    @Transactional(readOnly = true)
    public ToolkitRefreshPreview preview(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = requireEditable(ownerCcgid, exerciseId);
        Block block = blockReason(ownerCcgid, exercise);
        if (block != null) {
            return new ToolkitRefreshPreview(false, true, block.reason(), List.of(), false, false);
        }
        ExerciseFreeze freeze = resolveFreeze(ownerCcgid, exercise);
        return buildPreview(exercise, freeze);
    }

    /**
     * Replaces the frozen snapshot from the current Toolkit, recalculates SYSTEM median
     * when needed, and clears saved simulation results.
     */
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public UpdateExercisePeriodsResult refresh(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = requireEditable(ownerCcgid, exerciseId);
        Block block = blockReason(ownerCcgid, exercise);
        if (block != null) {
            throw new ApiException(block.status(), block.code(), block.reason());
        }
        ExerciseFreeze freeze = resolveFreeze(ownerCcgid, exercise);
        ToolkitRefreshPreview preview = buildPreview(exercise, freeze);
        if (!preview.changed()) {
            ExerciseResponse current = exercisesService.detail(ownerCcgid, exerciseId);
            return new UpdateExercisePeriodsResult(
                    current, List.of("Toolkit snapshot is already up to date."));
        }

        Instant now = clock.instant();
        exercise.clearFrozenToolkitChildren();
        exercises.saveAndFlush(exercise);
        freeze.reapplyChildren(exercise, now);
        exercises.saveAndFlush(exercise);

        List<String> notices = new ArrayList<>();
        notices.add("Toolkit snapshot was refreshed from the current Toolkit.");

        Optional<CycleTimeBaseline> active = baselines.findByExerciseIdAndActiveTrue(exerciseId);
        boolean manual = active.isPresent() && "MANUAL".equalsIgnoreCase(active.get().getBaselineType());
        if (!manual && exercise.hasTmsPeriod()) {
            systemCycleTime.refreshIfSystemOrAbsent(exerciseId, ownerCcgid);
            notices.add("SYSTEM median was recalculated from included TMS sessions.");
        }

        int cleared = scenarioCommits.clearResults(exerciseId, ResultClearScope.ALL);
        if (cleared > 0) {
            notices.add(ResultClearScope.ALL.notice(cleared));
        }
        RstExercise reloaded = access.requireOwned(ownerCcgid, exerciseId);
        if (reloaded.hasOfficialScenario()) {
            reloaded.clearOfficialScenario();
            exercises.saveAndFlush(reloaded);
            notices.add(
                    "Official scenario was cleared. Re-run simulation and set Official again before Submit.");
        }
        AuditDetail.Builder detail = AuditDetail.builder();
        preview.diffs().forEach(diff -> detail.change(diff.field(), diff.currentValue(), diff.nextValue()));
        notices.forEach(detail::note);
        reloaded.setLatestAuditEventId(audits.record(
                AuditObject.exercise(reloaded), AuditAction.UPDATE, "SUPERVISOR", detail.build()).getId());
        exercises.saveAndFlush(reloaded);

        return new UpdateExercisePeriodsResult(
                exercisesService.detail(ownerCcgid, exerciseId), notices);
    }

    private RstExercise requireEditable(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = access.requireOwned(ownerCcgid, exerciseId);
        if (!ExerciseLifecycle.canEdit(workflows.findByExerciseId(exerciseId).orElse(null))) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "exercise-not-editable",
                    "Toolkit snapshot can only be refreshed during Supervisor Sizing.");
        }
        return exercise;
    }

    private ExerciseFreeze resolveFreeze(String ownerCcgid, RstExercise exercise) {
        String covered = coverage.positionId("SUPERVISOR");
        return ExerciseFreeze.resolve(
                toolkits, workforce, ownerCcgid, exercise.getToolkitId(), covered);
    }

    private Block blockReason(String ownerCcgid, RstExercise exercise) {
        Toolkit toolkit = toolkits.findExistingById(exercise.getToolkitId()).orElse(null);
        if (toolkit == null) {
            return new Block(
                    HttpStatus.NOT_FOUND, "toolkit-not-found", "The Toolkit was not found.");
        }
        if (!toolkit.isEnabled()) {
            return new Block(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "toolkit-disabled",
                    "This Toolkit is disabled. Enable it before refreshing.");
        }
        ExerciseToolkitSnapshot snapshot = exercise.getToolkitSnapshot();
        if (snapshot == null) {
            return new Block(
                    HttpStatus.CONFLICT, "exercise-not-found", "The Exercise was not found.");
        }
        if (!sameIdentity(snapshot, toolkit)) {
            return new Block(
                    HttpStatus.CONFLICT,
                    "toolkit-identity-changed",
                    "Toolkit Center, Domain, PL3, or Supervisor position changed. Create a new Exercise.");
        }
        try {
            resolveFreeze(ownerCcgid, exercise);
        } catch (ApiException ex) {
            return new Block(ex.status(), ex.code(), refreshBlockReason(ex));
        }
        return null;
    }

    private ToolkitRefreshPreview buildPreview(RstExercise exercise, ExerciseFreeze freeze) {
        ExerciseToolkitSnapshot snapshot = exercise.getToolkitSnapshot();
        Toolkit toolkit = freeze.toolkit();
        List<ToolkitRefreshDiff> diffs = new ArrayList<>();
        addDiff(diffs, "Toolkit", snapshot.getToolkitName(), toolkit.getName());
        addDiff(
                diffs,
                "Combine subtask time",
                snapshot.isCombineSubtasksTime() ? "Yes" : "No",
                toolkit.isCombineSubtasksTime() ? "Yes" : "No");
        addDiff(
                diffs,
                "Subtasks",
                subtaskLabel(exercise.getSubtasks()),
                toolkitSubtaskLabel(toolkit.getSubtasks()));
        addDiff(
                diffs,
                "Shared KPI lines",
                kpiLabel(exercise.getSharedKpiLines()),
                freezeKpiLabel(freeze));
        addDiff(
                diffs,
                "Delivery HC",
                hc(sumHc(exercise.getSharedKpiLines())),
                hc(freezeHc(freeze)));

        Optional<CycleTimeBaseline> active = baselines.findByExerciseIdAndActiveTrue(exercise.getId());
        boolean manual = active.isPresent() && "MANUAL".equalsIgnoreCase(active.get().getBaselineType());
        boolean willRecalc = !manual && exercise.hasTmsPeriod();
        if (willRecalc) {
            String currentMedian = active.map(CycleTimeBaseline::getMedianSeconds)
                    .map(this::seconds)
                    .orElse("—");
            Optional<SystemCycleTimeBaselineWriter.SystemBaseline> next =
                    SystemCycleTimeBaselineWriter.computeSystemBaseline(
                            exerciseTmsSessions.findAllSessionRowsByExerciseId(exercise.getId()),
                            toolkit.isCombineSubtasksTime());
            String nextMedian = next.map(SystemCycleTimeBaselineWriter.SystemBaseline::seconds)
                    .map(this::seconds)
                    .orElse("—");
            addDiff(diffs, "SYSTEM median", currentMedian, nextMedian);
        } else if (manual) {
            diffs.add(new ToolkitRefreshDiff(
                    "Median source",
                    "Manual median input",
                    "Manual median input"));
        }

        boolean changed = diffs.stream()
                .anyMatch(diff -> !Objects.equals(diff.currentValue(), diff.nextValue()));
        return new ToolkitRefreshPreview(changed, false, null, diffs, willRecalc, manual);
    }

    private static boolean sameIdentity(ExerciseToolkitSnapshot snapshot, Toolkit toolkit) {
        return Objects.equals(snapshot.getSupervisorPositionId(), toolkit.getSupervisorPositionId())
                && Objects.equals(snapshot.getCenter(), toolkit.getCenter())
                && Objects.equals(snapshot.getDomain(), toolkit.getDomain())
                && Objects.equals(snapshot.getPl1(), toolkit.getPl1())
                && Objects.equals(snapshot.getPl2(), toolkit.getPl2())
                && Objects.equals(snapshot.getPl3Code(), toolkit.getPrimaryPl3Code());
    }

    private static String refreshBlockReason(ApiException ex) {
        if ("stale-shared-kpi-selection".equals(ex.code())) {
            return "Update the Toolkit Shared KPI selections first.";
        }
        if ("toolkit-out-of-scope".equals(ex.code())) {
            return "You no longer own this Toolkit scope.";
        }
        if ("shared-kpi-selection-required".equals(ex.code())) {
            return "The Toolkit needs at least one Shared KPI selection before refreshing.";
        }
        return ex.getMessage();
    }

    private static void addDiff(
            List<ToolkitRefreshDiff> diffs, String field, String currentValue, String nextValue) {
        diffs.add(new ToolkitRefreshDiff(field, dash(currentValue), dash(nextValue)));
    }

    private static String subtaskLabel(List<ExerciseSubtask> subtasks) {
        if (subtasks == null || subtasks.isEmpty()) {
            return "—";
        }
        return subtasks.stream().map(ExerciseSubtask::getName).reduce((a, b) -> a + ", " + b).orElse("—");
    }

    private static String toolkitSubtaskLabel(List<ToolkitSubtask> subtasks) {
        List<String> names = subtasks.stream()
                .filter(ToolkitSubtask::isEnabled)
                .map(ToolkitSubtask::getName)
                .toList();
        return names.isEmpty() ? "—" : String.join(", ", names);
    }

    private static String kpiLabel(List<ExerciseSharedKpiLine> lines) {
        if (lines == null || lines.isEmpty()) {
            return "0 lines";
        }
        return lines.size() + (lines.size() == 1 ? " line" : " lines");
    }

    private static String freezeKpiLabel(ExerciseFreeze freeze) {
        int count = freeze.toSnapshot().sharedKpis().size();
        return count + (count == 1 ? " line" : " lines");
    }

    private static BigDecimal sumHc(List<ExerciseSharedKpiLine> lines) {
        BigDecimal sum = BigDecimal.ZERO;
        for (ExerciseSharedKpiLine line : lines) {
            if (line.getDeliveryHc() != null) {
                sum = sum.add(line.getDeliveryHc());
            }
        }
        return sum;
    }

    private static BigDecimal freezeHc(ExerciseFreeze freeze) {
        return freeze.toSnapshot().sharedKpis().stream()
                .map(item -> item.deliveryHc() == null ? BigDecimal.ZERO : item.deliveryHc())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private String hc(BigDecimal value) {
        return value == null ? "—" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private String seconds(BigDecimal value) {
        return value == null ? "—" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + " s";
    }

    private static String dash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private record Block(HttpStatus status, String code, String reason) {
    }
}
