package com.cmacgm.gbs.rst.api.exercise.submission.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.security.Handler;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import org.junit.jupiter.api.Test;

class SubmissionOwnerTests {

    @Test
    void positionCoverageLoadsTheOccupantsExercise() {
        RstPrincipal delegate = new RstPrincipal(
                "S01040944",
                "Delegate",
                "delegate@example.com",
                Set.of("SUPERVISOR"),
                Set.of(),
                "GBS CHINA",
                "S01040944",
                "Delegate",
                UUID.randomUUID(),
                "175344");
        Handler handler = new Handler("S00813982", "Occupant", "S01040944", "Delegate");

        assertThat(SubmissionService.submitOwner(delegate, handler)).isEqualTo("S00813982");
    }

    @Test
    void ownSubmitLoadsTheCallersExercise() {
        RstPrincipal owner = new RstPrincipal(
                "S00813982",
                "Occupant",
                "owner@example.com",
                Set.of("SUPERVISOR"),
                Set.of(),
                "GBS CHINA");

        assertThat(SubmissionService.submitOwner(owner, Handler.self("S00813982", "Occupant")))
                .isEqualTo("S00813982");
    }
}
