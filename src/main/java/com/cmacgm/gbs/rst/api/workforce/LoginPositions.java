package com.cmacgm.gbs.rst.api.workforce;

import java.util.List;
import java.util.Set;

import com.cmacgm.gbs.rst.api.security.RstRoles;

/**
 * Position ids shown for the signed-in person.
 * Agent, Supervisor, Sr Manager, and Domain Head use the seats they hold.
 * LTH, Governance, and Admin use the same occupied positions. The seat label
 * may be Agent for an employee-only row, or a management role when that
 * position is also a manager.
 */
public final class LoginPositions {

    private LoginPositions() {
    }

    /**
     * @param workforce org seats
     * @param ccgid signed-in person
     * @param roles product roles on the login
     * @return position ids, empty when this login has no seat
     */
    public static List<String> of(WorkforceRead workforce, String ccgid, Set<String> roles) {
        if (!RstRoles.containsAny(roles, RstRoles.ALL)) {
            return List.of();
        }
        List<String> held = workforce.heldPositionIds(ccgid);
        return held == null ? List.of() : held;
    }
}
