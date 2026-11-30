package com.cmacgm.gbs.rst.api.exercise.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.common.paging.ListSort;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseResponse;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseSnapshot;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseToolkitView;

/**
 * Column sort for the supervisor Exercise list. Column ids match the table.
 */
public final class ExerciseListSort {

    public static final Set<String> FIELDS = Set.of(
            "exerciseCode",
            "toolkitName",
            "sizingMonth",
            "center",
            "domain",
            "pl1",
            "pl2",
            "pl3",
            "deliveryHc",
            "rightSizingHc",
            "productionSupport",
            "capacityCreation",
            "createdAt",
            "submittedAt",
            "archivedAt",
            "aging");

    public static final Set<String> TEXT = Set.of(
            "exerciseCode",
            "toolkitName",
            "sizingMonth",
            "center",
            "domain",
            "pl1",
            "pl2",
            "pl3");

    private static final Map<String, Function<ExerciseResponse, ?>> KEYS = Map.ofEntries(
            Map.entry("exerciseCode", ExerciseResponse::exerciseCode),
            Map.entry("toolkitName", ExerciseListSort::toolkitName),
            Map.entry("sizingMonth", ExerciseResponse::sizingMonth),
            Map.entry("center", ExerciseListSort::center),
            Map.entry("domain", ExerciseListSort::domain),
            Map.entry("pl1", ExerciseListSort::pl1),
            Map.entry("pl2", ExerciseListSort::pl2),
            Map.entry("pl3", ExerciseListSort::pl3),
            Map.entry("deliveryHc", ExerciseResponse::deliveryHc),
            Map.entry("rightSizingHc", ExerciseResponse::rightSizingHc),
            Map.entry("productionSupport", ExerciseResponse::productionSupport),
            Map.entry("capacityCreation", ExerciseResponse::capacityCreation),
            Map.entry("createdAt", ExerciseResponse::createdAt),
            Map.entry("submittedAt", ExerciseResponse::submittedAt),
            Map.entry("archivedAt", ExerciseResponse::archivedAt),
            Map.entry("aging", ExerciseResponse::agingDays));

    private ExerciseListSort() {
    }

    public static List<ExerciseResponse> order(List<ExerciseResponse> items, String sort, String direction) {
        return ListSort.order(items, sort, direction, FIELDS, TEXT, KEYS);
    }

    private static ExerciseToolkitView toolkit(ExerciseResponse item) {
        ExerciseSnapshot snapshot = item.snapshot();
        return snapshot == null ? null : snapshot.toolkit();
    }

    private static String toolkitName(ExerciseResponse item) {
        ExerciseToolkitView toolkit = toolkit(item);
        return toolkit == null ? null : toolkit.name();
    }

    private static String center(ExerciseResponse item) {
        ExerciseToolkitView toolkit = toolkit(item);
        return toolkit == null ? null : toolkit.center();
    }

    private static String domain(ExerciseResponse item) {
        ExerciseToolkitView toolkit = toolkit(item);
        return toolkit == null ? null : toolkit.domain();
    }

    private static String pl1(ExerciseResponse item) {
        ExerciseToolkitView toolkit = toolkit(item);
        return toolkit == null ? null : toolkit.pl1();
    }

    private static String pl2(ExerciseResponse item) {
        ExerciseToolkitView toolkit = toolkit(item);
        return toolkit == null ? null : toolkit.pl2();
    }

    private static String pl3(ExerciseResponse item) {
        ExerciseToolkitView toolkit = toolkit(item);
        return toolkit == null ? null : toolkit.pl3Name();
    }
}
