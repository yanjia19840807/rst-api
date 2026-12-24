package com.cmacgm.gbs.rst.api.toolkit.api.dto;

import java.util.List;

import com.cmacgm.gbs.rst.api.workforce.ScopeAgent;

/**
 * One page of Agents who can currently use a Toolkit, derived from the Center source.
 *
 * @param sourceMode TIMESHEET or MYHR_SKPI
 * @param processInScope true when Monthly or SKPI still has the process
 * @param emptyReason NO_AGENTS or PROCESS_OUT_OF_SCOPE when the unfiltered list is empty
 * @param items current page of occupied Agents
 * @param page 1-based page
 * @param pageSize page size
 * @param total matching Agents after the optional query filter
 * @param totalPages total page count, at least 1
 */
public record ToolkitScopeAgentsView(
        String sourceMode,
        boolean processInScope,
        String emptyReason,
        List<ScopeAgent> items,
        int page,
        int pageSize,
        long total,
        int totalPages) {

    public static final String NO_AGENTS = "NO_AGENTS";
    public static final String PROCESS_OUT_OF_SCOPE = "PROCESS_OUT_OF_SCOPE";
}
