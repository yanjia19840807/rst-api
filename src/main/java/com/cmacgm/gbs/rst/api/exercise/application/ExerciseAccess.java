package com.cmacgm.gbs.rst.api.exercise.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.delegation.application.PositionCoverage;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import com.cmacgm.gbs.rst.api.workflow.domain.ExerciseLifecycle;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exercise ownership / readability / editability checks shared across modules.
 */
@Service
public class ExerciseAccess {

    private final RstExerciseRepository exercises;
    private final ProcessInstanceRepository workflows;
    private final PositionCoverage coverage;
    private final WorkforceRead workforce;

    /**
     * Creates the Exercise access helper.
     *
     * @param exercises Exercise repository
     * @param workflows workflow instance repository
     * @param coverage covered Supervisor position
     * @param workforce seats used to inherit vacant-seat Exercises
     */
    public ExerciseAccess(
            RstExerciseRepository exercises,
            ProcessInstanceRepository workflows,
            PositionCoverage coverage,
            WorkforceRead workforce) {
        this.exercises = exercises;
        this.workflows = workflows;
        this.coverage = coverage;
        this.workforce = workforce;
    }

    /**
     * Exercises this Supervisor request may manage. Occupied coverage lists the
     * occupant's Exercises. Vacant Supervisor coverage lists Exercises of that
     * position. A later occupant also sees Exercises stored against the position
     * while the seat was empty.
     *
     * @param ownerCcgid Supervisor CCGID, or the signed-in user when the covered seat is vacant
     * @return exercises, newest created first
     */
    @Transactional(readOnly = true)
    public List<RstExercise> listOwned(String ownerCcgid) {
        if (coverage.coveringVacant("SUPERVISOR")) {
            return exercises.findBySupervisorPositionIdAndDeletedFalseOrderByCreatedAtDescIdAsc(
                    coverage.positionId("SUPERVISOR"));
        }
        Map<UUID, RstExercise> owned = new LinkedHashMap<>();
        for (RstExercise exercise :
                exercises.findByOwnerCcgidAndDeletedFalseOrderByCreatedAtDescIdAsc(ownerCcgid)) {
            owned.put(exercise.getId(), exercise);
        }
        if (ownerCcgid != null && !ownerCcgid.isBlank()) {
            for (String positionId : workforce.positionsForRole(ownerCcgid, "SUPERVISOR")) {
                for (RstExercise exercise :
                        exercises.findByOwnerCcgidAndDeletedFalseOrderByCreatedAtDescIdAsc(positionId)) {
                    owned.putIfAbsent(exercise.getId(), exercise);
                }
            }
        }
        return new ArrayList<>(owned.values());
    }

    /**
     * Loads a non-deleted Exercise owned by the given Supervisor.
     *
     * @param ownerCcgid Supervisor CCGID
     * @param exerciseId Exercise id
     * @return Exercise aggregate
     */
    @Transactional(readOnly = true)
    public RstExercise requireOwned(String ownerCcgid, UUID exerciseId) {
        RstExercise exercise = exercises.findByIdAndDeletedFalse(exerciseId)
                .orElseThrow(() -> notFound("exercise-not-found", "The Exercise was not found."));
        if (!owns(exercise, ownerCcgid)) {
            throw notFound("exercise-not-found", "The Exercise was not found.");
        }
        return exercise;
    }

    /**
     * Loads a non-deleted Exercise the principal may read: the owner, or any user when the
     * Exercise has a submission — so Approvers can open Submitted Exercise data.
     *
     * @param actorCcgid acting principal CCGID
     * @param exerciseId Exercise id
     * @return Exercise aggregate
     */
    @Transactional(readOnly = true)
    public RstExercise requireReadable(String actorCcgid, UUID exerciseId) {
        RstExercise exercise = exercises.findByIdAndDeletedFalse(exerciseId)
                .orElseThrow(() -> notFound("exercise-not-found", "The Exercise was not found."));
        if (owns(exercise, actorCcgid)) {
            return exercise;
        }
        if (workflows.findByExerciseId(exerciseId).isEmpty()) {
            throw notFound("exercise-not-found", "The Exercise was not found.");
        }
        return exercise;
    }

    /**
     * Ensures the Exercise is editable (IN_PROGRESS).
     *
     * @param exercise Exercise aggregate
     */
    public void requireEditable(RstExercise exercise) {
        if (!ExerciseLifecycle.canEdit(workflows.findByExerciseId(exercise.getId()).orElse(null))) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "exercise-not-editable",
                    "The Exercise is not editable in its current workflow status.");
        }
    }

    private boolean owns(RstExercise exercise, String ownerCcgid) {
        if (exercise == null) {
            return false;
        }
        if (coverage.coveringVacant("SUPERVISOR")) {
            return coveredSupervisorPosition(exercise, coverage.positionId("SUPERVISOR"));
        }
        if (ownerCcgid != null && ownerCcgid.equals(exercise.getOwnerCcgid())) {
            return true;
        }
        if (ownerCcgid == null || ownerCcgid.isBlank() || exercise.getOwnerCcgid() == null) {
            return false;
        }
        return workforce.positionsForRole(ownerCcgid, "SUPERVISOR").contains(exercise.getOwnerCcgid());
    }

    private static boolean coveredSupervisorPosition(RstExercise exercise, String covered) {
        return covered != null
                && exercise.getToolkitSnapshot() != null
                && covered.equals(exercise.getToolkitSnapshot().getSupervisorPositionId());
    }

    private static ApiException notFound(String code, String message) {
        return new ApiException(HttpStatus.NOT_FOUND, code, message);
    }
}
