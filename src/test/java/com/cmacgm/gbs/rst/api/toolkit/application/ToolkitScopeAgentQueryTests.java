package com.cmacgm.gbs.rst.api.toolkit.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.cmacgm.gbs.rst.api.workforce.ScopeAgent;
import org.junit.jupiter.api.Test;

class ToolkitScopeAgentQueryTests {

    private static final List<ScopeAgent> AGENTS = List.of(
            new ScopeAgent("AGENT012", "Test Agent AGENT012", "AGENT012"),
            new ScopeAgent("AGENT010", "Test Agent AGENT010", "AGENT010"),
            new ScopeAgent("AGENT011", "Li Wei", "POS-A-011"));

    @Test
    void filtersByNameCcgidOrPosition() {
        assertThat(ToolkitScopeAgentQuery.filter(AGENTS, "wei"))
                .extracting(ScopeAgent::ccgid)
                .containsExactly("AGENT011");
        assertThat(ToolkitScopeAgentQuery.filter(AGENTS, "agent010"))
                .extracting(ScopeAgent::ccgid)
                .containsExactly("AGENT010");
        assertThat(ToolkitScopeAgentQuery.filter(AGENTS, "pos-a"))
                .extracting(ScopeAgent::ccgid)
                .containsExactly("AGENT011");
    }

    @Test
    void sortsByNameAscendingWhenSortIsBlank() {
        assertThat(ToolkitScopeAgentQuery.order(AGENTS, null, null))
                .extracting(ScopeAgent::name)
                .containsExactly("Li Wei", "Test Agent AGENT010", "Test Agent AGENT012");
    }
}
