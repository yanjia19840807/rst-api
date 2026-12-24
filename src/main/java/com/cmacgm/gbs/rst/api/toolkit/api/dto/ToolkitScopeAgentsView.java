package com.cmacgm.gbs.rst.api.toolkit.api.dto;

import java.util.List;

import com.cmacgm.gbs.rst.api.workforce.ScopeAgent;

/**
 * Agents who can currently use a Toolkit, derived from the Center source.
 *
 * @param sourceMode TIMESHEET or MYHR_SKPI
 * @param processInScope true when Monthly or SKPI still has the process
 * @param emptyReason NO_AGENTS or PROCESS_OUT_OF_SCOPE when the list is empty
 * @param agents occupied Agents who can use the Toolkit
 */
public record ToolkitScopeAgentsView(
        String sourceMode,
        boolean processInScope,
        String emptyReason,
        List<ScopeAgent> agents) {

    public static final String NO_AGENTS = "NO_AGENTS";
    public static final String PROCESS_OUT_OF_SCOPE = "PROCESS_OUT_OF_SCOPE";
}
