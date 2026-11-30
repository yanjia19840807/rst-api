package com.cmacgm.gbs.rst.api.governance.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.common.paging.ListSort;
import com.cmacgm.gbs.rst.api.governance.api.dto.BenchmarkRow;
import com.cmacgm.gbs.rst.api.governance.api.dto.RepositoryRow;
import com.cmacgm.gbs.rst.api.governance.api.dto.SupportRepositoryRow;
import com.cmacgm.gbs.rst.api.governance.api.dto.ValidationWorkflowRow;

/**
 * Column sorts for the governance tables. Column ids match the screens.
 */
public final class GovernanceListSort {

    private static final Set<String> REPOSITORY_FIELDS = Set.of(
            "exerciseId", "toolkit", "sizingMonth", "country", "domain", "pl1", "pl2", "pl3",
            "carrier", "site", "kpi", "deliveryHc", "rsHc", "support", "capacityCreation",
            "capacityPct", "volumeYoY", "validatedDate");
    private static final Set<String> REPOSITORY_TEXT = Set.of(
            "exerciseId", "toolkit", "sizingMonth", "country", "domain", "pl1", "pl2", "pl3",
            "carrier", "site", "kpi");

    private static final Set<String> SUPPORT_FIELDS = Set.of(
            "exerciseNo", "toolkit", "sizingMonth", "center", "domain", "pl1", "pl2", "pl3",
            "standardCategory", "activity", "frequency", "volume", "uom", "fte", "validatedDate");
    private static final Set<String> SUPPORT_TEXT = Set.of(
            "exerciseNo", "toolkit", "sizingMonth", "center", "domain", "pl1", "pl2", "pl3",
            "standardCategory", "activity", "frequency", "uom");

    private static final Set<String> VALIDATION_FIELDS = Set.of(
            "exerciseNo", "toolkit", "sizingMonth", "gbs", "domain", "pl1", "pl2", "pl3",
            "currentStep", "currentOwner", "aging", "capacityCreation", "capacityPct",
            "volumeYoY", "submittedDate");
    private static final Set<String> VALIDATION_TEXT = Set.of(
            "exerciseNo", "toolkit", "sizingMonth", "gbs", "domain", "pl1", "pl2", "pl3",
            "currentStep", "currentOwner");

    private static final Set<String> BENCHMARK_FIELDS = Set.of(
            "exerciseNo", "sizingMonth", "gbs", "domain", "pl1", "pl2", "pl3", "carrier", "site",
            "sharedKpiLine", "cycleTime", "dailyCapacity", "supportRatio", "capacityCreation",
            "validatedDate");
    private static final Set<String> BENCHMARK_TEXT = Set.of(
            "exerciseNo", "sizingMonth", "gbs", "domain", "pl1", "pl2", "pl3", "carrier", "site",
            "sharedKpiLine");

    private static final Map<String, Function<RepositoryRow, ?>> REPOSITORY_KEYS = Map.ofEntries(
            Map.entry("exerciseId", RepositoryRow::exerciseId),
            Map.entry("toolkit", RepositoryRow::toolkit),
            Map.entry("sizingMonth", RepositoryRow::sizingMonth),
            Map.entry("country", RepositoryRow::country),
            Map.entry("domain", RepositoryRow::domain),
            Map.entry("pl1", RepositoryRow::pl1),
            Map.entry("pl2", RepositoryRow::pl2),
            Map.entry("pl3", RepositoryRow::pl3),
            Map.entry("carrier", RepositoryRow::carrier),
            Map.entry("site", RepositoryRow::site),
            Map.entry("kpi", RepositoryRow::kpi),
            Map.entry("deliveryHc", RepositoryRow::deliveryHc),
            Map.entry("rsHc", RepositoryRow::rsHc),
            Map.entry("support", RepositoryRow::support),
            Map.entry("capacityCreation", RepositoryRow::capacityCreation),
            Map.entry("capacityPct", RepositoryRow::capacityPct),
            Map.entry("volumeYoY", RepositoryRow::volumeYoY),
            Map.entry("validatedDate", RepositoryRow::validatedDate));

    private static final Map<String, Function<SupportRepositoryRow, ?>> SUPPORT_KEYS = Map.ofEntries(
            Map.entry("exerciseNo", SupportRepositoryRow::exerciseNo),
            Map.entry("toolkit", SupportRepositoryRow::toolkit),
            Map.entry("sizingMonth", SupportRepositoryRow::sizingMonth),
            Map.entry("center", SupportRepositoryRow::center),
            Map.entry("domain", SupportRepositoryRow::domain),
            Map.entry("pl1", SupportRepositoryRow::pl1),
            Map.entry("pl2", SupportRepositoryRow::pl2),
            Map.entry("pl3", SupportRepositoryRow::pl3),
            Map.entry("standardCategory", SupportRepositoryRow::standardCategory),
            Map.entry("activity", SupportRepositoryRow::activity),
            Map.entry("frequency", SupportRepositoryRow::frequency),
            Map.entry("volume", SupportRepositoryRow::volume),
            Map.entry("uom", SupportRepositoryRow::uom),
            Map.entry("fte", SupportRepositoryRow::fte),
            Map.entry("validatedDate", SupportRepositoryRow::validatedDate));

    private static final Map<String, Function<ValidationWorkflowRow, ?>> VALIDATION_KEYS = Map.ofEntries(
            Map.entry("exerciseNo", ValidationWorkflowRow::exerciseNo),
            Map.entry("toolkit", ValidationWorkflowRow::toolkit),
            Map.entry("sizingMonth", ValidationWorkflowRow::sizingMonth),
            Map.entry("gbs", ValidationWorkflowRow::gbs),
            Map.entry("domain", ValidationWorkflowRow::domain),
            Map.entry("pl1", ValidationWorkflowRow::pl1),
            Map.entry("pl2", ValidationWorkflowRow::pl2),
            Map.entry("pl3", ValidationWorkflowRow::pl3),
            Map.entry("currentStep", ValidationWorkflowRow::currentStep),
            Map.entry("currentOwner", ValidationWorkflowRow::currentOwner),
            Map.entry("aging", ValidationWorkflowRow::agingDays),
            Map.entry("capacityCreation", ValidationWorkflowRow::capacityCreation),
            Map.entry("capacityPct", ValidationWorkflowRow::capacityPct),
            Map.entry("volumeYoY", ValidationWorkflowRow::volumeYoY),
            Map.entry("submittedDate", ValidationWorkflowRow::submittedDate));

    private static final Map<String, Function<BenchmarkRow, ?>> BENCHMARK_KEYS = Map.ofEntries(
            Map.entry("exerciseNo", BenchmarkRow::exerciseNo),
            Map.entry("sizingMonth", BenchmarkRow::sizingMonth),
            Map.entry("gbs", BenchmarkRow::gbs),
            Map.entry("domain", BenchmarkRow::domain),
            Map.entry("pl1", BenchmarkRow::pl1),
            Map.entry("pl2", BenchmarkRow::pl2),
            Map.entry("pl3", BenchmarkRow::pl3),
            Map.entry("carrier", BenchmarkRow::carrier),
            Map.entry("site", BenchmarkRow::site),
            Map.entry("sharedKpiLine", BenchmarkRow::sharedKpiLine),
            Map.entry("cycleTime", BenchmarkRow::cycleTimeSeconds),
            Map.entry("dailyCapacity", BenchmarkRow::dailyCapacityPerAgent),
            Map.entry("supportRatio", BenchmarkRow::productionSupportRatioPct),
            Map.entry("capacityCreation", BenchmarkRow::capacityCreation),
            Map.entry("validatedDate", BenchmarkRow::validatedDate));

    private GovernanceListSort() {
    }

    public static List<RepositoryRow> repository(List<RepositoryRow> items, String sort, String direction) {
        return ListSort.order(items, sort, direction, REPOSITORY_FIELDS, REPOSITORY_TEXT, REPOSITORY_KEYS);
    }

    public static List<SupportRepositoryRow> support(List<SupportRepositoryRow> items, String sort, String direction) {
        return ListSort.order(items, sort, direction, SUPPORT_FIELDS, SUPPORT_TEXT, SUPPORT_KEYS);
    }

    public static List<ValidationWorkflowRow> validation(
            List<ValidationWorkflowRow> items, String sort, String direction) {
        return ListSort.order(items, sort, direction, VALIDATION_FIELDS, VALIDATION_TEXT, VALIDATION_KEYS);
    }

    public static List<BenchmarkRow> benchmark(List<BenchmarkRow> items, String sort, String direction) {
        return ListSort.order(items, sort, direction, BENCHMARK_FIELDS, BENCHMARK_TEXT, BENCHMARK_KEYS);
    }
}
