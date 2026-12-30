package com.cmacgm.gbs.rst.api.toolkit.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.common.paging.ListSort;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitResponse;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitResponse.SubtaskResponse;

/**
 * Column sort for the supervisor Toolkit list. Column ids match the table.
 */
public final class ToolkitListSort {

    public static final Set<String> FIELDS = Set.of(
            "name",
            "center",
            "domain",
            "pl1",
            "pl2",
            "pl3",
            "combineSubtasksTime",
            "referenceRequired",
            "subtasks",
            "createdAt",
            "enabled");

    public static final Set<String> TEXT = Set.of(
            "name", "center", "domain", "pl1", "pl2", "pl3", "combineSubtasksTime",
            "referenceRequired", "enabled");

    private static final Map<String, Function<ToolkitResponse, ?>> KEYS = Map.ofEntries(
            Map.entry("name", ToolkitResponse::name),
            Map.entry("center", ToolkitResponse::center),
            Map.entry("domain", ToolkitResponse::domain),
            Map.entry("pl1", ToolkitResponse::pl1),
            Map.entry("pl2", ToolkitResponse::pl2),
            Map.entry("pl3", ToolkitResponse::pl3Name),
            Map.entry("combineSubtasksTime", ToolkitResponse::combineSubtasksTime),
            Map.entry("referenceRequired", ToolkitResponse::referenceRequired),
            Map.entry("subtasks", ToolkitListSort::activeSubtaskCount),
            Map.entry("createdAt", ToolkitResponse::createdAt),
            Map.entry("enabled", ToolkitResponse::enabled));

    private ToolkitListSort() {
    }

    public static List<ToolkitResponse> order(List<ToolkitResponse> items, String sort, String direction) {
        return ListSort.order(items, sort, direction, FIELDS, TEXT, KEYS);
    }

    private static int activeSubtaskCount(ToolkitResponse toolkit) {
        if (toolkit.subtasks() == null) {
            return 0;
        }
        int count = 0;
        for (SubtaskResponse subtask : toolkit.subtasks()) {
            if (!subtask.isDeleted() && subtask.enabled()) {
                count++;
            }
        }
        return count;
    }
}
