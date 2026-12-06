package com.cmacgm.gbs.rst.api.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Login roles from SSO, the Daily organization seat, and Center Roles.
 * Agent is only the employee who has none of those other roles.
 */
public final class LoginRoles {

    private LoginRoles() {
    }

    /**
     * @param ssoNames parsed SSO names; {@code USER} is ignored
     * @param seatRoles roles stored on the person's organization seats
     * @param inOrganization {@code true} when the CCGID is in the active organization data
     * @param centerLth Center Roles LTH assignment
     * @param centerDomainHead Center Roles Domain Head assignment
     * @return login roles, empty when the person cannot sign in
     */
    public static Set<String> compose(
            Set<String> ssoNames,
            Collection<String> seatRoles,
            boolean inOrganization,
            boolean centerLth,
            boolean centerDomainHead) {
        Set<String> roles = new LinkedHashSet<>();
        if (contains(ssoNames, "LTH")) {
            roles.add(RstRoles.LOCAL_TRANSFORMATION_HEAD);
        }
        if (contains(ssoNames, "GOVERNANCE")) {
            roles.add(RstRoles.GOVERNANCE);
        }
        if (contains(ssoNames, "ADMIN")) {
            roles.add(RstRoles.ADMIN);
        }
        if (seatRoles != null) {
            for (String seatRole : seatRoles) {
                String role = normalize(seatRole);
                if (RstRoles.MANAGEMENT.contains(role)) {
                    roles.add(role);
                }
            }
        }
        if (centerDomainHead) {
            roles.add(RstRoles.DOMAIN_HEAD);
        }
        if (centerLth) {
            roles.add(RstRoles.LOCAL_TRANSFORMATION_HEAD);
        }
        if (roles.isEmpty() && inOrganization) {
            roles.add(RstRoles.AGENT);
        }
        return Set.copyOf(roles);
    }

    /**
     * @param roles resolved login roles
     * @return {@code true} when the login needs the person's GBS Center
     */
    public static boolean needsCenter(Set<String> roles) {
        if (roles == null || roles.isEmpty()) {
            return false;
        }
        if (roles.contains(RstRoles.LOCAL_TRANSFORMATION_HEAD)) {
            return true;
        }
        for (String role : roles) {
            if (RstRoles.TIMESHEET_USER_ROLES.contains(role)) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(Set<String> names, String name) {
        return names != null && names.contains(name);
    }

    private static String normalize(String role) {
        if (role == null || role.isBlank()) {
            return "";
        }
        return role.trim().toUpperCase(Locale.ROOT);
    }
}
