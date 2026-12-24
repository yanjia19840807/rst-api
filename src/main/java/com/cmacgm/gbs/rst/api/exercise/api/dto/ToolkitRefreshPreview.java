package com.cmacgm.gbs.rst.api.exercise.api.dto;

import java.util.List;

/**
 * Preview of refreshing an unsubmitted Exercise from the current Toolkit.
 */
public record ToolkitRefreshPreview(
        boolean changed,
        boolean blocked,
        String blockReason,
        List<ToolkitRefreshDiff> diffs,
        boolean willRecalculateSystemMedian,
        boolean manualMedianKept) {
}
