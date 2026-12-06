package com.cmacgm.gbs.rst.api.security;

import java.util.Optional;
import java.util.Set;

import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadConfigService;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;

/**
 * Login roles, display fields, and raw Center for one CCGID.
 * SSO and the dev identity filters both use this.
 */
public final class LoginIdentity {

    private LoginIdentity() {
    }

    /**
     * @param roles composed login roles, empty when the person cannot sign in
     * @param rawCenter organization center before canonicalization
     * @param displayName name from the organization row
     * @param email email from the organization row
     */
    public record Snapshot(Set<String> roles, String rawCenter, String displayName, String email) {
    }

    /**
     * @param workforce organization seats and people
     * @param domainHeads Center Roles assignments
     * @param ccgid identity
     * @param ssoNames parsed SSO names; {@code USER} is ignored
     * @return composed identity, with empty roles when sign-in must fail
     */
    public static Snapshot load(
            WorkforceRead workforce,
            DomainHeadConfigService domainHeads,
            String ccgid,
            Set<String> ssoNames) {
        TimesheetReadService.ProductSeat seat = Optional.ofNullable(workforce.findActiveProductSeat(ccgid))
                .orElse(Optional.empty())
                .orElse(null);
        OrgPerson person = seat == null
                ? Optional.ofNullable(workforce.findActivePerson(ccgid)).orElse(Optional.empty()).orElse(null)
                : null;
        Set<String> roles = LoginRoles.compose(
                ssoNames,
                seat == null || seat.roleTypes() == null ? Set.of() : seat.roleTypes(),
                seat != null || person != null,
                domainHeads.isAssignedLth(ccgid),
                domainHeads.isAssignedCdh(ccgid));
        return new Snapshot(
                roles,
                seat != null ? seat.center() : person == null ? null : person.getCenter(),
                seat != null ? seat.displayName() : person == null ? null : person.getName(),
                seat != null ? seat.email() : person == null ? null : person.getEmail());
    }
}
