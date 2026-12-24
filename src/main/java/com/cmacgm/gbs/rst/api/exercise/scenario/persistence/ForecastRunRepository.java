package com.cmacgm.gbs.rst.api.exercise.scenario.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.exercise.scenario.domain.ForecastRun;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence for forecast runs. */
public interface ForecastRunRepository extends JpaRepository<ForecastRun, UUID> {

    /**
     * Lists all forecast runs for a scenario.
     */
    List<ForecastRun> findByScenarioId(UUID scenarioId);

    /**
     * Finds the latest ACCEPTED forecast for a scenario at a given level.
     *
     * @param scenarioId scenario id
     * @param forecastLevel MONTHLY or DAILY
     * @param status run status
     * @return optional forecast
     */
    Optional<ForecastRun> findFirstByScenarioIdAndForecastLevelAndStatusOrderByRunNoDesc(
            UUID scenarioId, String forecastLevel, String status);
}
