package com.cmacgm.gbs.rst.api.toolkit.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.common.time.MonthKeys;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.HolidayView;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.SupportItemView;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.TeamSetupView;
import com.cmacgm.gbs.rst.api.exercise.associateddata.application.WorkingDaysService;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.ExerciseTeamSetup;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.SupportWorkloadMath;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitLatestStateView;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitLatestStateView.ToolkitDailyVolumeView;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitLatestStateView.ToolkitExerciseRefView;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitLatestStateView.ToolkitMonthlyVolumeView;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitLatestStateView.ToolkitSlotVolumeView;
import com.cmacgm.gbs.rst.api.toolkit.domain.ToolkitHoliday;
import com.cmacgm.gbs.rst.api.toolkit.domain.ToolkitProductionSupportItem;
import com.cmacgm.gbs.rst.api.toolkit.domain.ToolkitTeamSetup;
import com.cmacgm.gbs.rst.api.toolkit.domain.ToolkitVolumeDaily;
import com.cmacgm.gbs.rst.api.toolkit.domain.ToolkitVolumeMonthly;
import com.cmacgm.gbs.rst.api.toolkit.domain.ToolkitVolumeSlot;
import com.cmacgm.gbs.rst.api.workflow.domain.ExerciseLifecycle;
import com.cmacgm.gbs.rst.api.workflow.domain.ProcessInstance;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Assembles the Supervisor Toolkit detail latest-state read model.
 */
@Service
public class ToolkitLatestStateService {

    private static final BigDecimal SIXTY = new BigDecimal("60");

    private final ToolkitService toolkits;
    private final ToolkitAssociatedDataService associatedData;
    private final ToolkitVolumeService volumes;
    private final RstExerciseRepository exercises;
    private final ProcessInstanceRepository processes;
    private final WorkingDaysService workingDays;

    public ToolkitLatestStateService(
            ToolkitService toolkits,
            ToolkitAssociatedDataService associatedData,
            ToolkitVolumeService volumes,
            RstExerciseRepository exercises,
            ProcessInstanceRepository processes,
            WorkingDaysService workingDays) {
        this.toolkits = toolkits;
        this.associatedData = associatedData;
        this.volumes = volumes;
        this.exercises = exercises;
        this.processes = processes;
        this.workingDays = workingDays;
    }

    /**
     * Returns Toolkit latest Associated Data and related Exercises.
     *
     * @param ccgid Supervisor CCGID
     * @param toolkitId Toolkit id
     * @return latest-state view
     */
    @Transactional(readOnly = true)
    public ToolkitLatestStateView get(String ccgid, UUID toolkitId) {
        toolkits.requireManaged(ccgid, toolkitId);

        ToolkitTeamSetup team = associatedData.findTeamSetup(toolkitId).orElse(null);
        List<ToolkitProductionSupportItem> support = associatedData.listSupport(toolkitId);
        List<ToolkitHoliday> holidays = associatedData.listHolidays(toolkitId);
        UUID sourceExerciseId = sourceExerciseId(team, support, holidays);
        RstExercise source = sourceExerciseId == null
                ? null
                : exercises.findByIdAndDeletedFalse(sourceExerciseId).orElse(null);
        ExerciseTeamSetup scratch = scratchSetup(team);
        BigDecimal workingDaysPerYear = source == null ? null : workingDays.workingDaysPerYear(source);
        BigDecimal fteHours = SupportWorkloadMath.fteAnnualHours(scratch, workingDaysPerYear);

        List<RstExercise> related =
                exercises.findByToolkitIdAndOwnerCcgidAndDeletedFalseOrderByCreatedAtDescIdAsc(
                        toolkitId, ccgid);
        Map<UUID, ProcessInstance> processByExercise = related.isEmpty()
                ? Map.of()
                : processes.findByExerciseIdIn(related.stream().map(RstExercise::getId).toList()).stream()
                        .collect(Collectors.toMap(ProcessInstance::getExerciseId, Function.identity()));
        ProcessInstance sourceProcess = source == null
                ? null
                : processByExercise.getOrDefault(
                        source.getId(), processes.findByExerciseId(source.getId()).orElse(null));

        return new ToolkitLatestStateView(
                source == null ? null : toExerciseRef(source, sourceProcess),
                toTeamSetup(team, scratch, workingDaysPerYear),
                support.stream().map(item -> toSupport(item, workingDaysPerYear, fteHours)).toList(),
                holidays.stream().map(this::toHoliday).toList(),
                volumes.summarize(toolkitId),
                volumes.listMonthly(toolkitId).stream().map(this::toMonthly).toList(),
                volumes.listDaily(toolkitId).stream().map(this::toDaily).toList(),
                volumes.listSlot(toolkitId).stream().map(this::toSlot).toList(),
                related.stream()
                        .map(exercise -> toExerciseRef(exercise, processByExercise.get(exercise.getId())))
                        .toList());
    }

    private static UUID sourceExerciseId(
            ToolkitTeamSetup team,
            List<ToolkitProductionSupportItem> support,
            List<ToolkitHoliday> holidays) {
        if (team != null && team.getSourceExerciseId() != null) {
            return team.getSourceExerciseId();
        }
        if (!support.isEmpty()) {
            return support.getFirst().getSourceExerciseId();
        }
        if (!holidays.isEmpty()) {
            return holidays.getFirst().getSourceExerciseId();
        }
        return null;
    }

    private static ExerciseTeamSetup scratchSetup(ToolkitTeamSetup team) {
        if (team == null) {
            return null;
        }
        ExerciseTeamSetup scratch = ExerciseTeamSetup.emptyShell(UUID.randomUUID(), "toolkit", Instant.EPOCH);
        scratch.replaceInputs(team.toInput(), "toolkit", Instant.EPOCH);
        return scratch;
    }

    private static TeamSetupView toTeamSetup(
            ToolkitTeamSetup team, ExerciseTeamSetup scratch, BigDecimal workingDaysPerYear) {
        if (team == null || scratch == null) {
            return null;
        }
        return new TeamSetupView(
                team.getAgentsLt6m(),
                team.getAgents6To24m(),
                team.getAgents24To48m(),
                team.getAgentsGt48m(),
                null,
                scratch.workingHoursPerDay(),
                team.getPaidLeaveDays(),
                team.getOtherLeaveDays(),
                team.getWeekendCode(),
                team.getAvailabilityRatio(),
                team.getAutomationRatio(),
                scratch.capacityRatio(workingDaysPerYear),
                team.getMaxOvertimeMinutes(),
                team.getSlaType(),
                team.getSlaTargetRatio(),
                team.getSlaTurnaroundMinutes(),
                team.getSlaStartTime(),
                team.getSlaEndTime(),
                team.getSlaWeekendEnabled(),
                team.getWeekendShiftHc(),
                team.getSkeletonRatio(),
                scratch.totalAgents(),
                scratch.averageTenureYears(),
                workingDaysPerYear,
                scratch.maxCapacityDays(workingDaysPerYear),
                null,
                0L);
    }

    private static SupportItemView toSupport(
            ToolkitProductionSupportItem item, BigDecimal workingDaysPerYear, BigDecimal fteHours) {
        BigDecimal multiplier = SupportWorkloadMath.annualMultiplier(item.getFrequencyCode(), workingDaysPerYear);
        BigDecimal hours = null;
        BigDecimal fte = null;
        if (multiplier != null && item.getVolume() != null && item.getWorkloadPerUnitMinutes() != null) {
            hours = item.getVolume()
                    .multiply(item.getWorkloadPerUnitMinutes())
                    .multiply(multiplier)
                    .divide(SIXTY, 6, RoundingMode.HALF_UP);
            if (fteHours != null && fteHours.compareTo(BigDecimal.ZERO) > 0) {
                fte = hours.divide(fteHours, 6, RoundingMode.HALF_UP);
            }
        }
        return new SupportItemView(
                item.getId(),
                item.getLineageId(),
                item.getCategoryId(),
                item.getCategory(),
                item.getActivity(),
                item.getFrequencyCode(),
                item.getVolume(),
                item.getUnitOfMeasure(),
                item.getWorkloadPerUnitMinutes(),
                multiplier,
                hours,
                fte,
                item.getComments());
    }

    private HolidayView toHoliday(ToolkitHoliday holiday) {
        return new HolidayView(
                holiday.getId(), holiday.getHolidayDate(), holiday.getHolidayName(), holiday.getHolidayType());
    }

    private ToolkitMonthlyVolumeView toMonthly(ToolkitVolumeMonthly row) {
        return new ToolkitMonthlyVolumeView(
                MonthKeys.formatYearMonth(row.getMonth()), row.getActualVolume(), row.getCommercialRatio());
    }

    private ToolkitDailyVolumeView toDaily(ToolkitVolumeDaily row) {
        return new ToolkitDailyVolumeView(
                row.getVolumeDate(), row.getActualVolume(), row.getDailyAdjustmentRatio());
    }

    private ToolkitSlotVolumeView toSlot(ToolkitVolumeSlot row) {
        return new ToolkitSlotVolumeView(row.getSlotStartAt(), row.getSlotEndAt(), row.getActualVolume());
    }

    private static ToolkitExerciseRefView toExerciseRef(RstExercise exercise, ProcessInstance process) {
        return new ToolkitExerciseRefView(
                exercise.getId(),
                exercise.getExerciseCode(),
                MonthKeys.formatYearMonth(exercise.getSizingMonth()),
                ExerciseLifecycle.workflowStatus(process),
                exercise.getCreatedAt(),
                exercise.getSubmittedAt(),
                exercise.getValidatedAt());
    }
}
