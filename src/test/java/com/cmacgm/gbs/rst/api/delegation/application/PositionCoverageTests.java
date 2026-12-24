package com.cmacgm.gbs.rst.api.delegation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.security.RstAuthenticationToken;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.Occupant;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class PositionCoverageTests {

    @Mock
    private WorkforceRead workforce;

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void occupiedCoverageUsesTheLiveOccupant() {
        signInCovering("POS-SUP");
        when(workforce.occupant("POS-SUP")).thenReturn(new Occupant("POS-SUP", "SUP001", "Zoe"));
        PositionCoverage coverage = new PositionCoverage(workforce);

        assertThat(coverage.coveringVacant("SUPERVISOR")).isFalse();
        assertThat(coverage.subjectCcgid("AGENT001", "SUPERVISOR")).isEqualTo("SUP001");
    }

    @Test
    void vacantCoverageHasNoPersonSubject() {
        signInCovering("POS-SUP");
        when(workforce.occupant("POS-SUP")).thenReturn(null);
        PositionCoverage coverage = new PositionCoverage(workforce);

        assertThat(coverage.coveringVacant("SUPERVISOR")).isTrue();
        assertThat(coverage.positionId("SUPERVISOR")).isEqualTo("POS-SUP");
        assertThat(coverage.subjectCcgid("AGENT001", "SUPERVISOR")).isEqualTo("AGENT001");
    }

    private static void signInCovering(String positionId) {
        RstPrincipal principal = new RstPrincipal(
                "AGENT001",
                "Swallow",
                "swallow@dev.local",
                Set.of("SUPERVISOR"),
                Set.of(),
                "GBS INDIA",
                "AGENT001",
                "Swallow",
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                positionId);
        SecurityContextHolder.getContext()
                .setAuthentication(new RstAuthenticationToken(principal, "n/a", java.util.List.of()));
    }
}
