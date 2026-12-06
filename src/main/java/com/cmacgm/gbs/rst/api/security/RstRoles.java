package com.cmacgm.gbs.rst.api.security;

import java.util.Set;

/**
 * Canonical RST product roles. Same codes as the organization {@code roleType}.
 * SSO {@code USER} is ignored.
 */
public final class RstRoles {

    public static final String AGENT = "AGENT";
    public static final String SUPERVISOR = "SUPERVISOR";
    public static final String SR_MANAGER = "SR_MANAGER";
    public static final String DOMAIN_HEAD = "DOMAIN_HEAD";
    public static final String LOCAL_TRANSFORMATION_HEAD = "LOCAL_TRANSFORMATION_HEAD";
    public static final String GOVERNANCE = "GOVERNANCE";
    public static final String ADMIN = "ADMIN";

    public static final Set<String> ALL = Set.of(
            AGENT,
            SUPERVISOR,
            SR_MANAGER,
            DOMAIN_HEAD,
            LOCAL_TRANSFORMATION_HEAD,
            GOVERNANCE,
            ADMIN);

    /** Roles stored on an organization seat. */
    public static final Set<String> TIMESHEET_USER_ROLES = Set.of(
            AGENT, SUPERVISOR, SR_MANAGER, DOMAIN_HEAD);

    /**
     * Supervisor, Sr Manager, and Domain Head.
     * A position that has one of these is not also Agent.
     */
    public static final Set<String> MANAGEMENT = Set.of(SUPERVISOR, SR_MANAGER, DOMAIN_HEAD);

    /**
     * May grant the positions they occupy, and may assign a position in their scope.
     * Agent, Governance, and Admin are excluded. A login that also holds one of
     * these roles keeps that role's delegation rights.
     */
    public static final Set<String> GRANT = Set.of(
            SUPERVISOR, SR_MANAGER, DOMAIN_HEAD, LOCAL_TRANSFORMATION_HEAD);

    /**
     * May assign a delegate to a position in their scope.
     * Same roles as {@link #GRANT}.
     */
    public static final Set<String> ASSIGN = GRANT;

    private RstRoles() {
    }

    /**
     * @param roles caller roles
     * @param allowed accepted roles
     * @return true when the two sets share a role
     */
    public static boolean containsAny(Set<String> roles, Set<String> allowed) {
        if (roles == null || roles.isEmpty() || allowed == null || allowed.isEmpty()) {
            return false;
        }
        for (String role : roles) {
            if (allowed.contains(role)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Role check for {@code @PreAuthorize}. Does not look at delegation state.
     *
     * @param principal caller
     * @return true when the caller may grant the positions they occupy
     */
    public static boolean mayGrant(RstPrincipal principal) {
        return principal != null && containsAny(principal.roles(), GRANT);
    }

    /**
     * Role check for {@code @PreAuthorize}. Does not look at delegation state.
     *
     * @param principal caller
     * @return true when the caller may assign a position in their scope
     */
    public static boolean mayAssign(RstPrincipal principal) {
        return principal != null && containsAny(principal.roles(), ASSIGN);
    }
}
