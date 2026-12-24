package com.cmacgm.gbs.rst.api.toolkit.application;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.common.paging.ListSort;
import com.cmacgm.gbs.rst.api.workforce.ScopeAgent;

/**
 * Filter and column sort for Agents who can use a Toolkit. Column ids match the table.
 */
public final class ToolkitScopeAgentQuery {

    public static final Set<String> FIELDS = Set.of("name", "ccgid", "positionId");
    public static final Set<String> TEXT = FIELDS;
    public static final String DEFAULT_SORT = "name";

    private static final Map<String, Function<ScopeAgent, ?>> KEYS = Map.of(
            "name", ScopeAgent::name,
            "ccgid", ScopeAgent::ccgid,
            "positionId", ScopeAgent::positionId);

    private ToolkitScopeAgentQuery() {
    }

    public static List<ScopeAgent> filter(List<ScopeAgent> agents, String query) {
        if (agents == null || agents.isEmpty()) {
            return List.of();
        }
        if (query == null || query.isBlank()) {
            return agents;
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        return agents.stream().filter(agent -> matches(agent, needle)).toList();
    }

    public static List<ScopeAgent> order(List<ScopeAgent> agents, String sort, String direction) {
        String field = sort == null || sort.isBlank() ? DEFAULT_SORT : sort;
        String dir = direction == null || direction.isBlank() ? "asc" : direction;
        return ListSort.order(agents, field, dir, FIELDS, TEXT, KEYS);
    }

    private static boolean matches(ScopeAgent agent, String needle) {
        return contains(agent.name(), needle)
                || contains(agent.ccgid(), needle)
                || contains(agent.positionId(), needle);
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }
}
