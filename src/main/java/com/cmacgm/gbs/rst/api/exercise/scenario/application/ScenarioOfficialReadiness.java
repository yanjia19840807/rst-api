package com.cmacgm.gbs.rst.api.exercise.scenario.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.MonthlySizingResult;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.Scenario;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.SimulationRun;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.MonthlySizingResultRepository;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.SimulationRunRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Official / Submit package: measured Right Sizing HC plus committed monthly sizing.
 * Daily forecast and Slot Simulation are optional. A Daily forecast can be calculated
 * only when the Exercise Daily Volume grid has at least one Actual.
 */
@Component
public class ScenarioOfficialReadiness {

    private static final String ACCEPTED = "ACCEPTED";

    private final SimulationRunRepository simulationRuns;
    private final MonthlySizingResultRepository monthlyResults;

    public ScenarioOfficialReadiness(
            SimulationRunRepository simulationRuns,
            MonthlySizingResultRepository monthlyResults) {
        this.simulationRuns = simulationRuns;
        this.monthlyResults = monthlyResults;
    }

    /**
     * Ensures the scenario has a positive Right Sizing HC and matching committed monthly sizing.
     *
     * @param scenario candidate Official scenario
     * @param gate {@code Official} or {@code Submit}
     */
    public void requireReady(Scenario scenario, String gate) {
        BigDecimal hc = scenario.getRightSizingHc();
        SimulationRun monthly = accepted(scenario.getId(), "MONTHLY_SIZING");
        List<MonthlySizingResult> rows =
                monthly == null ? List.of() : monthlyResults.findBySimulationRunId(monthly.getId());
        boolean hasMonthly = monthly != null && !rows.isEmpty();
        if (hc == null || hc.signum() <= 0 || !hasMonthly) {
            throw unprocessable("sizing-results-required", missingSizingMessage(gate));
        }
        BigDecimal expected = hc.setScale(6, RoundingMode.HALF_UP);
        for (MonthlySizingResult row : rows) {
            if (row.getRightSizingHc() == null
                    || row.getRightSizingHc().setScale(6, RoundingMode.HALF_UP).compareTo(expected) != 0) {
                throw unprocessable(
                        "sizing-hc-mismatch",
                        "Saved Sizing results do not match the current Right Sizing HC. "
                                + "Run Sizing Simulation again before " + gate + ".");
            }
        }
    }

    private static String missingSizingMessage(String gate) {
        if ("Submit".equals(gate)) {
            return "The Official Scenario has no saved Sizing results. "
                    + "Run Sizing Simulation first.";
        }
        return "This scenario has no saved Sizing results. Run Sizing Simulation first.";
    }

    private SimulationRun accepted(UUID scenarioId, String runType) {
        return simulationRuns
                .findFirstByScenarioIdAndRunTypeAndStatusOrderByRunNoDesc(scenarioId, runType, ACCEPTED)
                .orElse(null);
    }

    private static ApiException unprocessable(String code, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }
}
