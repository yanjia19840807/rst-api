package com.cmacgm.gbs.rst.api.exercise.scenario.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.exercise.scenario.domain.SimulationRun;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence for simulation runs. */
public interface SimulationRunRepository extends JpaRepository<SimulationRun, UUID> {

    /**
     * Lists all simulation runs for a scenario.
     */
    List<SimulationRun> findByScenarioId(UUID scenarioId);

    /**
     * Finds the latest ACCEPTED simulation of a type for a scenario.
     *
     * @param scenarioId scenario id
     * @param runType run type
     * @param status status
     * @return optional simulation
     */
    Optional<SimulationRun> findFirstByScenarioIdAndRunTypeAndStatusOrderByRunNoDesc(
            UUID scenarioId, String runType, String status);
}
