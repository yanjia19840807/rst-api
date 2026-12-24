package com.cmacgm.gbs.rst.api.exercise.api.dto;

/**
 * One frozen Toolkit field that would change on refresh.
 */
public record ToolkitRefreshDiff(String field, String currentValue, String nextValue) {
}
