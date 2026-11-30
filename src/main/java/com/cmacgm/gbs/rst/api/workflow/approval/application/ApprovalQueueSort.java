package com.cmacgm.gbs.rst.api.workflow.approval.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.common.paging.ListSort;
import com.cmacgm.gbs.rst.api.workflow.approval.api.dto.ApprovalQueueItem;

/**
 * Column sort for the approval queue. Column ids match the table.
 */
public final class ApprovalQueueSort {

    public static final Set<String> FIELDS = Set.of(
            "exerciseCode",
            "toolkitName",
            "sizingMonth",
            "center",
            "domain",
            "pl1",
            "pl2",
            "pl3Name",
            "deliveryHc",
            "rightSizingHc",
            "productionSupport",
            "capacityCreation",
            "submittedAt",
            "previousStepAt",
            "myCompletedAt",
            "aging");

    public static final Set<String> TEXT = Set.of(
            "exerciseCode", "toolkitName", "sizingMonth", "center", "domain", "pl1", "pl2", "pl3Name");

    private static final Map<String, Function<ApprovalQueueItem, ?>> KEYS = Map.ofEntries(
            Map.entry("exerciseCode", ApprovalQueueItem::exerciseCode),
            Map.entry("toolkitName", ApprovalQueueItem::toolkitName),
            Map.entry("sizingMonth", ApprovalQueueItem::sizingMonth),
            Map.entry("center", ApprovalQueueItem::center),
            Map.entry("domain", ApprovalQueueItem::domain),
            Map.entry("pl1", ApprovalQueueItem::pl1),
            Map.entry("pl2", ApprovalQueueItem::pl2),
            Map.entry("pl3Name", ApprovalQueueItem::pl3Name),
            Map.entry("deliveryHc", ApprovalQueueItem::deliveryHc),
            Map.entry("rightSizingHc", ApprovalQueueItem::rightSizingHc),
            Map.entry("productionSupport", ApprovalQueueItem::productionSupport),
            Map.entry("capacityCreation", ApprovalQueueItem::capacityCreation),
            Map.entry("submittedAt", ApprovalQueueItem::submittedAt),
            Map.entry("previousStepAt", ApprovalQueueItem::previousStepAt),
            Map.entry("myCompletedAt", ApprovalQueueItem::myCompletedAt),
            Map.entry("aging", ApprovalQueueItem::agingDays));

    private ApprovalQueueSort() {
    }

    public static List<ApprovalQueueItem> order(List<ApprovalQueueItem> items, String sort, String direction) {
        return ListSort.order(items, sort, direction, FIELDS, TEXT, KEYS);
    }
}
