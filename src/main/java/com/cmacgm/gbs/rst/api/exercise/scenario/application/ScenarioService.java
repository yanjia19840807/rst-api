package com.cmacgm.gbs.rst.api.exercise.scenario.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.workingdays.WeekendCode;
import com.cmacgm.gbs.rst.api.exercise.cycletime.persistence.CycleTimeBaselineRepository;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.exercise.application.ExerciseAccess;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.Scenario;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.ScenarioShift;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.ScenarioRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.ShiftRequest;
import com.cmacgm.gbs.rst.api.exercise.scenario.api.dto.CreateScenarioRequest;
import com.cmacgm.gbs.rst.api.exercise.scenario.api.dto.ScenarioView;
import com.cmacgm.gbs.rst.api.exercise.scenario.api.dto.ShiftView;
import com.cmacgm.gbs.rst.api.exercise.scenario.api.dto.UpdateScenarioIdentityRequest;
import com.cmacgm.gbs.rst.api.exercise.scenario.api.dto.UpdateScenarioRequest;

/**
 * Scenario CRUD and Official promotion for Supervisor Exercises.
 */
@Service
public class ScenarioService {

    private final ExerciseAccess exercises;
    private final RstExerciseRepository exerciseRepository;
    private final ScenarioRepository scenarios;
    private final CycleTimeBaselineRepository baselines;
    private final ScenarioOfficialReadiness officialReadiness;
    private final AuditRecorder audits;
    private final Clock clock;

    /**
     * Creates the Scenario service.
     */
    public ScenarioService(
            ExerciseAccess exercises,
            RstExerciseRepository exerciseRepository,
            ScenarioRepository scenarios,
            CycleTimeBaselineRepository baselines,
            ScenarioOfficialReadiness officialReadiness,
            AuditRecorder audits,
            Clock clock) {
        this.exercises = exercises;
        this.exerciseRepository = exerciseRepository;
        this.scenarios = scenarios;
        this.baselines = baselines;
        this.officialReadiness = officialReadiness;
        this.audits = audits;
        this.clock = clock;
    }

    /**
     * Lists non-deleted scenarios for an Exercise.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param exerciseId Exercise id
     * @return scenarios
     */
    @Transactional(readOnly = true)
    public List<ScenarioView> list(String ownerCcgid, UUID exerciseId) {
        exercises.requireReadable(ownerCcgid, exerciseId);
        return scenarios.findByExerciseIdAndDeletedFalseOrderByCreatedAtAsc(exerciseId).stream()
                .map(this::toView)
                .toList();
    }

    /**
     * Creates a DRAFT scenario.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param exerciseId Exercise id
     * @param request create payload
     * @return created scenario
     */
    @Transactional
    public ScenarioView create(String ownerCcgid, UUID exerciseId, CreateScenarioRequest request) {
        RstExercise exercise = exercises.requireOwned(ownerCcgid, exerciseId);
        exercises.requireEditable(exercise);
        Instant now = clock.instant();
        String scenarioCode = resolveScenarioCode(exerciseId, request.scenarioCode());
        Scenario scenario = Scenario.createDraft(
                exerciseId,
                scenarioCode,
                request.name(),
                request.description(),
                request.rightSizingHc(),
                now);
        touch(exercise, AuditDetail.builder()
                .change("Scenario", null, label(scenario))
                .change("Right Sizing HC", null, scenario.getRightSizingHc())
                .build());
        return toView(scenarios.save(scenario));
    }

    private void touch(RstExercise exercise, AuditDetail detail) {
        exercise.setLatestAuditEventId(
                audits.record(AuditObject.exercise(exercise), AuditAction.UPDATE, "SUPERVISOR", detail).getId());
        exerciseRepository.save(exercise);
    }

    private static String label(Scenario scenario) {
        return scenario.getScenarioCode() + " · " + scenario.getName();
    }

    private String officialLabel(RstExercise exercise) {
        return exercise.getOfficialScenarioId() == null
                ? null
                : scenarios.findById(exercise.getOfficialScenarioId()).map(ScenarioService::label).orElse(null);
    }

    private static String shiftLabel(Scenario scenario) {
        return scenario.getShifts().stream()
                .sorted(Comparator.comparing(ScenarioShift::getShiftNo))
                .map(shift -> "#" + shift.getShiftNo() + " " + shift.getStartTime() + ", "
                        + shift.getDurationMinutes().stripTrailingZeros().toPlainString() + " min, "
                        + shift.getHeadcount() + " HC, " + shift.getWeekendCode())
                .collect(Collectors.joining("; "));
    }

    /**
     * Uses the requested code when free; otherwise allocates the next {@code S{n}} across all
     * historical codes for the exercise (including soft-deleted).
     */

    private String resolveScenarioCode(UUID exerciseId, String requested) {
        String trimmed = requested == null ? "" : requested.trim();
        if (!trimmed.isBlank()
                && !scenarios.existsByExerciseIdAndScenarioCodeAndDeletedFalse(exerciseId, trimmed)) {
            return trimmed;
        }
        int max = 0;
        for (String code : scenarios.findScenarioCodesByExerciseId(exerciseId)) {
            if (code == null) {
                continue;
            }
            String normalized = code.trim();
            if (normalized.length() > 1
                    && (normalized.charAt(0) == 'S' || normalized.charAt(0) == 's')) {
                try {
                    max = Math.max(max, Integer.parseInt(normalized.substring(1)));
                } catch (NumberFormatException ignored) {
                    // non-numeric codes are ignored for allocation
                }
            }
        }
        return "S" + (max + 1);
    }

    /**
     * Returns a scenario detail.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param exerciseId Exercise id
     * @param scenarioId Scenario id
     * @return scenario
     */
    @Transactional(readOnly = true)
    public ScenarioView detail(String ownerCcgid, UUID exerciseId, UUID scenarioId) {
        exercises.requireReadable(ownerCcgid, exerciseId);
        return toView(requireScenario(exerciseId, scenarioId));
    }

    /**
     * Updates a live scenario header and Right Sizing HC.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param exerciseId Exercise id
     * @param scenarioId Scenario id
     * @param request update payload
     * @return updated scenario
     */
    @Transactional
    public ScenarioView update(
            String ownerCcgid, UUID exerciseId, UUID scenarioId, UpdateScenarioRequest request) {
        return save(ownerCcgid, exerciseId, scenarioId, request, null, null);
    }

    /**
     * Updates a live scenario name and description. Right Sizing HC, shifts and
     * committed simulation snapshots stay unchanged.
     */
    @Transactional
    public ScenarioView updateIdentity(
            String ownerCcgid,
            UUID exerciseId,
            UUID scenarioId,
            UpdateScenarioIdentityRequest request) {
        return update(
                ownerCcgid,
                exerciseId,
                scenarioId,
                new UpdateScenarioRequest(request.name(), request.description(), null));
    }

    /**
     * Updates the header and, when {@code shifts} is given, the Slot Simulation shift
     * inputs. One save writes one audit event, and none when nothing changed.
     *
     * @param shifts new shift inputs, or null to keep the current ones
     * @param note what else this save did, or null
     */
    @Transactional
    ScenarioView save(
            String ownerCcgid,
            UUID exerciseId,
            UUID scenarioId,
            UpdateScenarioRequest request,
            List<ShiftRequest> shifts,
            String note) {
        RstExercise exercise = exercises.requireOwned(ownerCcgid, exerciseId);
        exercises.requireEditable(exercise);
        Scenario scenario = requireScenario(exerciseId, scenarioId);
        requireWorking(scenario);
        if (shifts != null && shifts.size() > Scenario.MAX_SHIFTS) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "shift-limit-exceeded",
                    "A scenario can have at most " + Scenario.MAX_SHIFTS + " shifts.");
        }
        String code = "Scenario " + scenario.getScenarioCode();
        String name = scenario.getName();
        String description = scenario.getDescription();
        BigDecimal hc = scenario.getRightSizingHc();
        String oldShifts = shiftLabel(scenario);
        scenario.updateDraft(request.name(), request.description(), request.rightSizingHc());
        if (shifts != null) {
            scenario.replaceShifts(toShifts(shifts, ownerCcgid, clock.instant()));
        }
        AuditDetail detail = AuditDetail.builder()
                .change(code + " name", name, scenario.getName())
                .change(code + " description", description, scenario.getDescription())
                .change(code + " Right Sizing HC", hc, scenario.getRightSizingHc())
                .change(code + " shifts", oldShifts, shiftLabel(scenario))
                .note(note == null ? null : code + ": " + note)
                .build();
        if (detail != null) {
            touch(exercise, detail);
        }
        return toView(scenarios.save(scenario));
    }

    /**
     * Soft-deletes a live scenario. Clearing Official also drops the Exercise pointer.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param exerciseId Exercise id
     * @param scenarioId Scenario id
     */
    @Transactional
    public void delete(String ownerCcgid, UUID exerciseId, UUID scenarioId) {
        RstExercise exercise = exercises.requireOwned(ownerCcgid, exerciseId);
        exercises.requireEditable(exercise);
        Scenario scenario = requireScenario(exerciseId, scenarioId);
        requireWorking(scenario);
        AuditDetail.Builder detail = AuditDetail.builder().change("Scenario", label(scenario), null);
        if (scenario.getId().equals(exercise.getOfficialScenarioId())) {
            exercise.clearOfficialScenario();
            detail.note("It was the Official scenario.");
        }
        scenario.softDelete();
        scenarios.save(scenario);
        touch(exercise, detail.build());
    }

    /**
     * Points the Exercise at a live scenario as Official. Does not create a scenario.
     *
     * <p>Official is only {@code rst_exercise.official_scenario_id}. The selected row stays
     * Draft and can be switched again before Submit. Requires an active Cycle Time baseline,
     * a positive Right Sizing HC, and committed monthly sizing. Daily forecast and Slot
     * Simulation are optional.
     */
    @Transactional
    public ScenarioView markOfficial(String ownerCcgid, UUID exerciseId, UUID scenarioId) {
        RstExercise exercise = exercises.requireOwned(ownerCcgid, exerciseId);
        exercises.requireEditable(exercise);
        Scenario scenario = requireScenario(exerciseId, scenarioId);
        if (scenario.getId().equals(exercise.getOfficialScenarioId())) {
            return toView(scenario);
        }
        requireWorking(scenario);

        baselines.findByExerciseIdAndActiveTrue(exerciseId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "cycle-time-required",
                        "Set a Cycle Time median in Associated Data → TMS before marking Official. "
                                + "Apply a TMS period, or enter a manual median."));
        officialReadiness.requireReady(scenario, "Official");

        AuditDetail detail = AuditDetail.builder()
                .change("Official scenario", officialLabel(exercise), label(scenario))
                .build();
        exercise.setOfficialScenario(scenario.getId());
        touch(exercise, detail);
        return toView(scenario);
    }

    /**
     * Ensures the Exercise has an Official Scenario selected (Submit gate).
     *
     * @param exercise Exercise aggregate
     * @return official scenario id
     */
    public UUID requireOfficialScenarioId(RstExercise exercise) {
        UUID scenarioId = exercise.getOfficialScenarioId();
        if (scenarioId == null) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "official-scenario-required",
                    "Set a scenario as Official before Submit.");
        }
        return scenarioId;
    }

    private Scenario requireScenario(UUID exerciseId, UUID scenarioId) {
        return scenarios.findByIdAndExerciseIdAndDeletedFalse(scenarioId, exerciseId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "scenario-not-found", "The Scenario was not found."));
    }

    private static void requireWorking(Scenario scenario) {
        if (!scenario.isWorking()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "scenario-not-editable",
                    "Only a live scenario can be modified.");
        }
    }

    private ScenarioView toView(Scenario scenario) {
        List<ShiftView> shifts = scenario.getShifts().stream()
                .sorted(Comparator.comparing(ScenarioShift::getShiftNo))
                .map(s -> new ShiftView(
                        s.getId(), s.getShiftNo(), s.getStartTime(), s.getDurationMinutes(),
                        s.getHeadcount(), s.getWeekendCode()))
                .toList();
        return new ScenarioView(
                scenario.getId(),
                scenario.getScenarioCode(),
                scenario.getName(),
                scenario.getDescription(),
                scenario.getStatus(),
                scenario.getRightSizingHc(),
                scenario.getVersion(),
                shifts);
    }

    List<ScenarioShift> toShifts(
            List<ShiftRequest> requests,
            String actorCcgid,
            Instant now) {
        List<ScenarioShift> shifts = new ArrayList<>();
        if (requests == null) {
            return shifts;
        }
        for (var request : requests) {
            shifts.add(ScenarioShift.create(
                    request.shiftNo(),
                    request.startTime(),
                    request.durationMinutes(),
                    request.headcount(),
                    requireWeekendCode(request.weekendCode()),
                    actorCcgid,
                    now));
        }
        return shifts;
    }

    private static String requireWeekendCode(String raw) {
        try {
            return WeekendCode.storedValue(raw);
        } catch (IllegalArgumentException ignored) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "invalid-weekend-code",
                    "Set Team Weekend for each shift in Shift Inputs.");
        }
    }
}
