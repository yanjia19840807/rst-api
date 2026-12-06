package com.cmacgm.gbs.rst.api.workforce;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.cmacgm.gbs.rst.api.security.RstRoles;

/**
 * Organization roles stored on one position.
 * A position that is Supervisor, Sr Manager, or Domain Head is not also Agent.
 */
public final class OrgRoleSet {

    private OrgRoleSet() {
    }

    /**
     * @param roles stored role types
     * @return the same roles, without Agent when a management role is present
     */
    public static Set<String> normalize(Collection<String> roles) {
        return Set.copyOf(normalizeList(roles));
    }

    /**
     * @param roles stored role types, in read order
     * @return the same roles, without Agent when a management role is present
     */
    public static List<String> normalizeList(Collection<String> roles) {
        if (roles == null || roles.isEmpty()) {
            return List.of();
        }
        List<String> ordered = new ArrayList<>();
        boolean managed = false;
        for (String role : roles) {
            String normalized = normalize(role);
            if (normalized.isEmpty() || ordered.contains(normalized)) {
                continue;
            }
            if (RstRoles.MANAGEMENT.contains(normalized)) {
                managed = true;
            }
            ordered.add(normalized);
        }
        if (managed) {
            ordered.remove(RstRoles.AGENT);
        }
        return List.copyOf(ordered);
    }

    private static String normalize(String role) {
        if (role == null || role.isBlank()) {
            return "";
        }
        return role.trim().toUpperCase(Locale.ROOT);
    }
}
