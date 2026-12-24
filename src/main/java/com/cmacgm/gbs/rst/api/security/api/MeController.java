package com.cmacgm.gbs.rst.api.security.api;

import java.util.List;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.mail.application.SsoProfileService;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.api.dto.CurrentUserResponse;
import com.cmacgm.gbs.rst.api.security.dev.DevIdentityProperties;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.workforce.LoginPositions;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Returns the authenticated principal used by the web client header/session.
 */
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final SsoProfileService profiles;
    private final ObjectProvider<DevIdentityProperties> devIdentity;
    private final WorkforceRead workforce;

    /**
     * @param profiles SSO directory
     * @param devIdentity identity switches; registered for every runtime profile
     * @param timesheet ACTIVE Daily people
     */
    public MeController(
            SsoProfileService profiles,
            ObjectProvider<DevIdentityProperties> devIdentity,
            WorkforceRead workforce) {
        this.profiles = profiles;
        this.devIdentity = devIdentity;
        this.workforce = workforce;
    }

    /**
     * @param principal current security principal
     * @return caller identity (CCGID, display name, roles)
     */
    @GetMapping
    public CurrentUserResponse me(@AuthenticationPrincipal RstPrincipal principal) {
        if (principal == null) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "unauthenticated",
                    "Authentication is required.");
        }
        profiles.touch(principal);
        DevIdentityProperties properties = devIdentity.getIfAvailable();
        Boolean overrideEnabled = properties == null
                ? null
                : properties.isOverrideEnabled() || properties.isUrlOverrideEnabled();
        String jobRole = workforce.findActiveJobRole(principal.ccgid());
        List<String> positionIds = LoginPositions.of(workforce, principal.ccgid(), principal.roles());
        List<String> coveredRoles = principal.delegatedPositionId() == null
                ? List.of()
                : workforce.roleTypesOfPosition(principal.delegatedPositionId());
        String occupantName = null;
        if (principal.delegatedPositionId() != null) {
            TimesheetReadService.Occupant occupant = workforce.occupant(principal.delegatedPositionId());
            occupantName = occupant == null ? null : occupant.name();
        }
        return CurrentUserResponse.from(
                principal,
                overrideEnabled,
                jobRole,
                positionIds,
                coveredRoles,
                occupantName,
                workforce.sourceMode(principal.center()));
    }
}
