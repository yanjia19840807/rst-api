package com.cmacgm.gbs.rst.api.security;

/**
 * Method-security expressions for delegation.
 * The role lists live on {@link RstRoles}.
 */
public final class DelegationAccess {

    public static final String GRANT =
            "T(com.cmacgm.gbs.rst.api.security.RstRoles).mayGrant(principal)";

    public static final String ASSIGN =
            "T(com.cmacgm.gbs.rst.api.security.RstRoles).mayAssign(principal)";

    private DelegationAccess() {
    }
}
