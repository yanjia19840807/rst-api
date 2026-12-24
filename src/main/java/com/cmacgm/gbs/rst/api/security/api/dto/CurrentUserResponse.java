package com.cmacgm.gbs.rst.api.security.api.dto;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.security.RstPrincipal;

/**
 * Authenticated caller identity for the UI header / client session.
 */
public record CurrentUserResponse(
        String ccgid,
        String displayName,
        String email,
        List<String> roles,
        List<String> scopes,
        String center,
        String sourceMode,
        String jobRole,
        List<String> positionIds,
        ActorView actor,
        UUID delegationId,
        String delegatedPositionId,
        List<String> delegatedPositionRoles,
        String delegatedOccupantName,
        Boolean devOverrideEnabled) {

    /**
     * Maps the current principal.
     *
     * @param principal security principal
     * @return response
     */
    public static CurrentUserResponse from(RstPrincipal principal) {
        return from(principal, null, null);
    }

    /**
     * Maps the current principal and whether header/query identity override is on.
     *
     * @param principal security principal
     * @param devOverrideEnabled {@code true} when {@code app.security.dev-identity.override-enabled}
     *        is on; {@code null} outside {@code dev}/{@code test}
     * @return response
     */
    public static CurrentUserResponse from(RstPrincipal principal, Boolean devOverrideEnabled) {
        return from(principal, devOverrideEnabled, null);
    }

    /**
     * Maps the current principal, override flag, and Timesheet job role.
     *
     * @param principal security principal
     * @param devOverrideEnabled {@code true} when {@code app.security.dev-identity.override-enabled}
     *        is on; {@code null} outside {@code dev}/{@code test}
     * @param jobRole Timesheet {@code emp_job_role} when the caller is in the ACTIVE Daily snapshot
     * @return response
     */
    public static CurrentUserResponse from(
            RstPrincipal principal, Boolean devOverrideEnabled, String jobRole) {
        return from(principal, devOverrideEnabled, jobRole, List.of(), List.of(), null);
    }

    /**
     * @param delegatedPositionRoles roles covered by {@code delegatedPositionId}; empty otherwise
     * @param delegatedOccupantName current occupant of {@code delegatedPositionId}, if any
     */
    public static CurrentUserResponse from(
            RstPrincipal principal,
            Boolean devOverrideEnabled,
            String jobRole,
            List<String> positionIds,
            List<String> delegatedPositionRoles,
            String delegatedOccupantName) {
        return from(
                principal,
                devOverrideEnabled,
                jobRole,
                positionIds,
                delegatedPositionRoles,
                delegatedOccupantName,
                null);
    }

    /**
     * @param sourceMode TIMESHEET or MYHR_SKPI for the caller's Center
     */
    public static CurrentUserResponse from(
            RstPrincipal principal,
            Boolean devOverrideEnabled,
            String jobRole,
            List<String> positionIds,
            List<String> delegatedPositionRoles,
            String delegatedOccupantName,
            String sourceMode) {
        ActorView actor = new ActorView(principal.actorCcgid(), principal.actorDisplayName());
        List<String> coveredRoles = principal.delegatedPositionId() == null
                ? List.of()
                : List.copyOf(delegatedPositionRoles);
        List<String> positions = positionIds == null ? List.of() : List.copyOf(positionIds);
        return new CurrentUserResponse(
                principal.ccgid(),
                principal.displayName(),
                principal.email(),
                List.copyOf(principal.roles()),
                scopesFor(sourceMode, principal.scopes()),
                principal.center(),
                sourceMode,
                jobRole,
                positions,
                actor,
                principal.delegationId(),
                principal.delegatedPositionId(),
                coveredRoles,
                principal.delegatedPositionId() == null ? null : delegatedOccupantName,
                devOverrideEnabled);
    }

    /**
     * Prefer the Center's data source over legacy token scopes that always said TIMESHEET.
     */
    private static List<String> scopesFor(String sourceMode, Set<String> principalScopes) {
        if (sourceMode != null && !sourceMode.isBlank()) {
            return List.of(sourceMode, "SELF");
        }
        return principalScopes == null ? List.of() : List.copyOf(principalScopes);
    }

    /**
     * Real signed-in user.
     */
    public record ActorView(String ccgid, String displayName) {
    }
}
