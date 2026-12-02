package com.cmacgm.gbs.rst.api.governance.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.common.time.CenterDates;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.ExerciseProductionSupportItem;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.ExerciseTeamSetup;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.SupportWorkloadMath;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseProductionSupportItemRepository;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseTeamSetupRepository;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseSharedKpiLine;
import com.cmacgm.gbs.rst.api.exercise.domain.ExerciseToolkitSnapshot;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.geography.application.GeographyService;
import com.cmacgm.gbs.rst.api.governance.api.dto.DashboardView;
import com.cmacgm.gbs.rst.api.exercise.associateddata.application.WorkingDaysService;
import com.cmacgm.gbs.rst.api.exercise.scenario.application.sizing.SizingMath;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.Scenario;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.ScenarioRepository;
import com.cmacgm.gbs.rst.api.security.RstCenters;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterDeliveryHc;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.CenterDeliveryHcRepository;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.timesheet.domain.MonthlyScope;
import com.cmacgm.gbs.rst.api.timesheet.domain.ProcessScope;
import com.cmacgm.gbs.rst.api.timesheet.domain.SupervisorDeliveryHc;
import com.cmacgm.gbs.rst.api.timesheet.persistence.ProcessScopeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds Global Dashboard cards and aging tables from the Delivery HC of every
 * RST center. A Timesheet center uses its ACTIVE Monthly KPI. A MyHR + SKPI
 * center uses the ACTIVE SKPI center Delivery HC. APPROVED Exercise lines age
 * that HC.
 */
@Service
public class DashboardService {

    private final TimesheetReadService timesheet;
    private final CenterSourceService centerSources;
    private final CenterDeliveryHcRepository centerDeliveryHc;
    private final ProcessScopeRepository processScopes;
    private final RstExerciseRepository exercises;
    private final ScenarioRepository scenarios;
    private final ExerciseProductionSupportItemRepository supportItems;
    private final ExerciseTeamSetupRepository teamSetups;
    private final WorkingDaysService workingDaysService;
    private final GeographyService geography;
    private final Clock clock;

    /**
     * @param timesheet ACTIVE Monthly KPI Delivery HC and scopes
     * @param centerSources which centers read Timesheet or MyHR + SKPI
     * @param centerDeliveryHc ACTIVE SKPI Delivery HC
     * @param processScopes ACTIVE SKPI process domain
     * @param exercises APPROVED / UNDER_REVIEW Exercises
     * @param scenarios Official Scenario + Right Sizing HC
     * @param supportItems production support inputs
     * @param teamSetups Team Setup used for Support FTE
     * @param workingDaysService working days for Support FTE
     * @param geography region and cluster country limits
     * @param clock as-of clock for quarter and YTD
     */
    public DashboardService(
            TimesheetReadService timesheet,
            CenterSourceService centerSources,
            CenterDeliveryHcRepository centerDeliveryHc,
            ProcessScopeRepository processScopes,
            RstExerciseRepository exercises,
            ScenarioRepository scenarios,
            ExerciseProductionSupportItemRepository supportItems,
            ExerciseTeamSetupRepository teamSetups,
            WorkingDaysService workingDaysService,
            GeographyService geography,
            Clock clock) {
        this.timesheet = timesheet;
        this.centerSources = centerSources;
        this.centerDeliveryHc = centerDeliveryHc;
        this.processScopes = processScopes;
        this.exercises = exercises;
        this.scenarios = scenarios;
        this.supportItems = supportItems;
        this.teamSetups = teamSetups;
        this.workingDaysService = workingDaysService;
        this.geography = geography;
        this.clock = clock;
    }

    /**
     * Aggregates applicable KPI Delivery HC, aging, stuck reviews, and YTD capacity.
     *
     * @param ownerCcgid signed-in user, used to resolve personal clusters
     * @param regions selected region names; empty leaves the domain table unfiltered
     * @param clusters selected cluster names; empty leaves the domain table unfiltered
     * @return dashboard payload; header cards and the center chart ignore region and cluster
     */
    @Transactional(readOnly = true)
    public DashboardView build(String ownerCcgid, List<String> regions, List<String> clusters) {
        Set<String> domainCountries = geography.countryLimit(ownerCcgid, regions, clusters);
        LocalDate today = LocalDate.now(clock);
        Set<String> myhrCenters = centerSources.centersWith(CenterSource.MYHR_SKPI);
        List<RstExercise> approved = exercises.findApprovedRepositoryExercises();
        Map<String, LocalDate> latestApproved = latestApprovedByKpiKey(approved);
        Map<String, LocalDate> latestShared = latestApprovedBySharedKey(approved);
        Map<String, String> domainByObligation = domainByObligation();
        Map<String, String> domainByProcess = domainByProcess(myhrCenters);
        List<DashboardMath.KpiCoverage> statuses = new ArrayList<>();
        BigDecimal deliveryHc = BigDecimal.ZERO;
        for (SupervisorDeliveryHc row : timesheet.dashboardKpis()) {
            if (usesSharedKpi(row.getCenter(), myhrCenters)) {
                continue;
            }
            deliveryHc = deliveryHc.add(nz(row.getHc()));
            if (row.getHc() == null || row.getHc().signum() <= 0) {
                continue;
            }
            String coverageKey = DashboardMath.kpiKey(
                    row.getCenter(),
                    row.getSupervisorPositionId(),
                    row.getPl3Code(),
                    row.getCarrier(),
                    row.getSite(),
                    row.getCustomerCountry());
            if (coverageKey.isEmpty()) {
                continue;
            }
            String obligationKey = DashboardMath.key(
                    row.getCenter(), row.getSupervisorPositionId(), row.getPl3Code());
            String domain = obligationKey.isEmpty()
                    ? ""
                    : domainByObligation.getOrDefault(obligationKey, "");
            statuses.add(new DashboardMath.KpiCoverage(
                    row.getCenter(),
                    domain,
                    DashboardMath.bucket(latestApproved.get(coverageKey), today),
                    row.getHc(),
                    row.getCustomerCountry()));
        }
        for (CenterDeliveryHc row : centerDeliveryHc.findActive()) {
            if (!usesSharedKpi(row.getCenter(), myhrCenters)) {
                continue;
            }
            deliveryHc = deliveryHc.add(nz(row.getHc()));
            if (row.getHc() == null || row.getHc().signum() <= 0) {
                continue;
            }
            String coverageKey = DashboardMath.sharedKey(
                    row.getCenter(),
                    row.getPl3Code(),
                    row.getCarrier(),
                    row.getSite(),
                    row.getCustomerCountry());
            if (coverageKey.isEmpty()) {
                continue;
            }
            String domain = domainByProcess.getOrDefault(row.getCenter() + '\u0001' + row.getPl3Code(), "");
            statuses.add(new DashboardMath.KpiCoverage(
                    row.getCenter(),
                    domain,
                    DashboardMath.bucket(latestShared.get(coverageKey), today),
                    row.getHc(),
                    row.getCustomerCountry()));
        }
        return new DashboardView(
                DashboardMath.metrics(
                        statuses,
                        exercises.countUnderReview(),
                        capacityYtd(approved, today.getYear()),
                        deliveryHc),
                DashboardMath.centers(statuses, RstCenters.ALL),
                DashboardMath.domainsByCenter(statuses, domainCountries));
    }

    private static boolean usesSharedKpi(String center, Set<String> myhrCenters) {
        String canonical = RstCenters.canonicalize(center);
        return canonical != null && myhrCenters.contains(canonical);
    }

    private Map<String, String> domainByProcess(Set<String> myhrCenters) {
        Map<String, String> domains = new HashMap<>();
        for (ProcessScope row : processScopes.findActiveShared()) {
            if (!usesSharedKpi(row.getCenter(), myhrCenters)) {
                continue;
            }
            String pl3 = row.getPl3Code();
            if (pl3 == null || pl3.isBlank()) {
                continue;
            }
            domains.put(row.getCenter() + '\u0001' + pl3, row.getDomain() == null ? "" : row.getDomain());
        }
        return domains;
    }

    private Map<String, String> domainByObligation() {
        Map<String, String> domains = new HashMap<>();
        for (MonthlyScope row : timesheet.dashboardObligations()) {
            String key = DashboardMath.key(row.getCenter(), row.getSupervisorPositionId(), row.getPl3Code());
            if (key.isEmpty()) {
                continue;
            }
            domains.put(key, row.getDomain());
        }
        return domains;
    }

    private static Map<String, LocalDate> latestApprovedByKpiKey(List<RstExercise> approved) {
        Map<String, LocalDate> latest = new HashMap<>();
        for (RstExercise exercise : approved) {
            ExerciseToolkitSnapshot snapshot = exercise.getToolkitSnapshot();
            if (snapshot == null || exercise.getValidatedAt() == null) {
                continue;
            }
            LocalDate validated = CenterDates.dateOf(exercise.getValidatedAt(), snapshot.getCenter());
            if (validated == null) {
                continue;
            }
            for (ExerciseSharedKpiLine line : exercise.getSharedKpiLines()) {
                String key = DashboardMath.kpiKey(
                        snapshot.getCenter(),
                        snapshot.getSupervisorPositionId(),
                        snapshot.getPl3Code(),
                        line.getCarrier(),
                        line.getSite(),
                        line.getCustomerCountry());
                if (key.isEmpty()) {
                    continue;
                }
                LocalDate previous = latest.get(key);
                if (previous == null || validated.isAfter(previous)) {
                    latest.put(key, validated);
                }
            }
        }
        return latest;
    }

    private static Map<String, LocalDate> latestApprovedBySharedKey(List<RstExercise> approved) {
        Map<String, LocalDate> latest = new HashMap<>();
        for (RstExercise exercise : approved) {
            ExerciseToolkitSnapshot snapshot = exercise.getToolkitSnapshot();
            if (snapshot == null || exercise.getValidatedAt() == null) {
                continue;
            }
            LocalDate validated = CenterDates.dateOf(exercise.getValidatedAt(), snapshot.getCenter());
            if (validated == null) {
                continue;
            }
            for (ExerciseSharedKpiLine line : exercise.getSharedKpiLines()) {
                String key = DashboardMath.sharedKey(
                        snapshot.getCenter(),
                        snapshot.getPl3Code(),
                        line.getCarrier(),
                        line.getSite(),
                        line.getCustomerCountry());
                if (key.isEmpty()) {
                    continue;
                }
                LocalDate previous = latest.get(key);
                if (previous == null || validated.isAfter(previous)) {
                    latest.put(key, validated);
                }
            }
        }
        return latest;
    }

    private BigDecimal capacityYtd(List<RstExercise> approved, int year) {
        List<RstExercise> ytd = approved.stream()
                .filter(exercise -> exercise.getValidatedAt() != null
                        && exercise.getToolkitSnapshot() != null
                        && CenterDates.dateOf(
                                exercise.getValidatedAt(),
                                exercise.getToolkitSnapshot().getCenter()).getYear() == year)
                .toList();
        if (ytd.isEmpty()) {
            return null;
        }
        Map<UUID, BigDecimal> rightSizingByExercise = rightSizingByExercise(ytd);
        Map<UUID, BigDecimal> supportByExercise = supportByExercise(ytd);
        Map<UUID, BigDecimal> actualByExercise = actualByExercise(ytd);
        BigDecimal total = BigDecimal.ZERO;
        boolean any = false;
        for (RstExercise exercise : ytd) {
            BigDecimal rightSizing = rightSizingByExercise.get(exercise.getId());
            if (rightSizing == null) {
                continue;
            }
            BigDecimal capacity = SizingMath.capacityCreation(
                    actualByExercise.getOrDefault(exercise.getId(), BigDecimal.ZERO),
                    rightSizing,
                    supportByExercise.get(exercise.getId()));
            if (capacity == null) {
                continue;
            }
            total = total.add(capacity);
            any = true;
        }
        return any ? total : null;
    }

    private Map<UUID, BigDecimal> rightSizingByExercise(List<RstExercise> approved) {
        List<UUID> scenarioIds = approved.stream()
                .map(RstExercise::getOfficialScenarioId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<UUID, UUID> exerciseByScenario = new HashMap<>();
        for (RstExercise exercise : approved) {
            if (exercise.getOfficialScenarioId() != null) {
                exerciseByScenario.put(exercise.getOfficialScenarioId(), exercise.getId());
            }
        }
        Map<UUID, BigDecimal> result = new HashMap<>();
        if (scenarioIds.isEmpty()) {
            return result;
        }
        for (Scenario scenario : scenarios.findAllById(scenarioIds)) {
            UUID exerciseId = exerciseByScenario.get(scenario.getId());
            if (exerciseId == null) {
                continue;
            }
            BigDecimal rs = rightSizingHc(scenario);
            if (rs != null) {
                result.put(exerciseId, rs);
            }
        }
        return result;
    }

    private Map<UUID, BigDecimal> supportByExercise(List<RstExercise> approved) {
        List<UUID> exerciseIds = approved.stream().map(RstExercise::getId).toList();
        Map<UUID, List<ExerciseProductionSupportItem>> itemsByExercise = new HashMap<>();
        for (ExerciseProductionSupportItem item :
                supportItems.findByExerciseIdInAndDeletedFalse(exerciseIds)) {
            itemsByExercise.computeIfAbsent(item.getExerciseId(), ignored -> new ArrayList<>()).add(item);
        }
        Map<UUID, ExerciseTeamSetup> setups = new HashMap<>();
        for (ExerciseTeamSetup setup : teamSetups.findAllById(exerciseIds)) {
            setups.put(setup.getExerciseId(), setup);
        }
        Map<UUID, BigDecimal> result = new HashMap<>();
        for (RstExercise exercise : approved) {
            result.put(exercise.getId(), productionSupport(
                    itemsByExercise.getOrDefault(exercise.getId(), List.of()),
                    setups.get(exercise.getId()),
                    workingDaysService.workingDaysPerYear(exercise.getId())));
        }
        return result;
    }

    private Map<UUID, BigDecimal> actualByExercise(List<RstExercise> exercises) {
        List<UUID> exerciseIds = exercises.stream().map(RstExercise::getId).toList();
        Map<UUID, BigDecimal> result = new HashMap<>();
        for (ExerciseTeamSetup setup : teamSetups.findAllById(exerciseIds)) {
            result.put(setup.getExerciseId(), SizingMath.actualHeadcount(setup.totalAgents()));
        }
        return result;
    }

    private static BigDecimal rightSizingHc(Scenario scenario) {
        return scenario.getRightSizingHc();
    }

    private static BigDecimal productionSupport(
            List<ExerciseProductionSupportItem> items,
            ExerciseTeamSetup setup,
            BigDecimal workingDays) {
        return SupportWorkloadMath.totalSupportFte(items, setup, workingDays);
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
