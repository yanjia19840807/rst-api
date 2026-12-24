package com.cmacgm.gbs.rst.api.delegation.application;

import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * The position the signed-in user is covering on this request, if any.
 * Roles come from the principal the delegation filter already built, so a
 * later read uses the same position and roles as authorization.
 */
@Component
public class PositionCoverage {

    private final WorkforceRead workforce;

    /**
     * @param timesheet current occupant of a covered position
     */
    public PositionCoverage(WorkforceRead workforce) {
        this.workforce = workforce;
    }

    /**
     * @param roleType role the covered position must include
     * @return position id, or null when this request is not covering that role
     */
    public String positionId(String roleType) {
        RstPrincipal principal = currentPrincipal();
        if (principal == null
                || principal.delegatedPositionId() == null
                || principal.roles() == null
                || !principal.roles().contains(roleType)) {
            return null;
        }
        return principal.delegatedPositionId();
    }

    /**
     * @param roleType role the covered position must include
     * @return true when this request covers that role and the seat has no occupant
     */
    public boolean coveringVacant(String roleType) {
        String covered = positionId(roleType);
        if (covered == null) {
            return false;
        }
        var occupant = workforce.occupant(covered);
        return occupant == null
                || occupant.ccgid() == null
                || occupant.ccgid().isBlank()
                || occupant.ccgid().equalsIgnoreCase(covered);
    }

    /**
     * Person whose records of {@code roleType} this request should read and write.
     * When the covered position includes that role and still has an occupant, the
     * occupant is the subject. A vacant covered seat has no person subject; callers
     * that own records by position use {@link #positionId(String)} and
     * {@link #coveringVacant(String)}.
     *
     * @param actorCcgid signed-in user
     * @param roleType AGENT, SUPERVISOR, or another seat role
     * @return subject CCGID
     */
    public String subjectCcgid(String actorCcgid, String roleType) {
        String covered = positionId(roleType);
        if (covered == null) {
            return actorCcgid;
        }
        var occupant = workforce.occupant(covered);
        if (occupant == null || occupant.ccgid() == null || occupant.ccgid().isBlank()) {
            return actorCcgid;
        }
        if (occupant.ccgid().equalsIgnoreCase(covered)) {
            return actorCcgid;
        }
        return occupant.ccgid();
    }

    private static RstPrincipal currentPrincipal() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof RstPrincipal principal)) {
            return null;
        }
        return principal;
    }
}
