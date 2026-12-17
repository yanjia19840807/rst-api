package com.cmacgm.gbs.rst.api.security.dev;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadConfigService;
import com.cmacgm.gbs.rst.api.domainhead.application.LthSeatSync;
import com.cmacgm.gbs.rst.api.security.LoginIdentity;
import com.cmacgm.gbs.rst.api.security.LoginRoles;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;

/**
 * Resolves a configured CCGID into an {@link RstPrincipal} without persisting a local user row.
 * Display names are taken from the active organization data when available.
 */
@Service
@Profile({"dev", "uat", "pre", "prod", "test"})
@ConditionalOnExpression("${app.security.dev-identity.override-enabled:false} or ${app.security.dev-identity.url-override-enabled:false}")
public class DevIdentityService {

    private static final Logger log = LoggerFactory.getLogger(DevIdentityService.class);

    private final WorkforceRead workforce;
    private final DomainHeadConfigService domainHeads;
    private final LthSeatSync lthSeats;
    private final ConcurrentHashMap<String, RstPrincipal> cache = new ConcurrentHashMap<>();

    public DevIdentityService(
            WorkforceRead workforce, DomainHeadConfigService domainHeads, LthSeatSync lthSeats) {
        this.workforce = workforce;
        this.domainHeads = domainHeads;
        this.lthSeats = lthSeats;
    }

    /**
     * Login roles for a dev CCGID with no SSO names. Same composition as SSO {@code USER}.
     *
     * @param ccgid identity
     * @return composed login roles
     */
    public Set<String> timesheetRoles(String ccgid) {
        return loginRoles(ccgid, Set.of());
    }

    /**
     * @param ccgid identity
     * @param ssoNames parsed SSO names; {@code USER} is ignored
     * @return composed login roles
     */
    public Set<String> loginRoles(String ccgid, Set<String> ssoNames) {
        Set<String> roles = LoginIdentity.load(workforce, domainHeads, ccgid, ssoNames).roles();
        if (roles.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "dev-identity-roles-missing",
                    "CCGID has no active organization role or Center Roles CDH/LTH assignment.");
        }
        boolean ssoLth = ssoNames != null && ssoNames.stream().anyMatch(name -> "LTH".equalsIgnoreCase(name));
        if (ssoLth || roles.contains(RstRoles.LOCAL_TRANSFORMATION_HEAD)) {
            lthSeats.syncOnLogin(ccgid, ssoLth);
        }
        return roles;
    }

    public RstPrincipal resolve(String ccgid, Set<String> roles, String center) {
        return resolve(ccgid, roles, center, false);
    }

    /**
     * @param ssoCenter when true, center follows SSO: LTH and a Timesheet user use the
     *                  organization center, and Governance or Admin has none
     */
    public RstPrincipal resolve(String ccgid, Set<String> roles, String center, boolean ssoCenter) {
        if (ccgid == null || ccgid.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "dev-identity-missing",
                    "app.security.dev-identity.ccgid is not configured.");
        }
        String key = ccgid.trim().toUpperCase(Locale.ROOT);
        if (roles != null && roles.contains(RstRoles.LOCAL_TRANSFORMATION_HEAD)) {
            lthSeats.syncOnLogin(key);
        }
        String resolvedCenter = center == null || center.isBlank() ? null : center.trim();
        String cacheKey = key + "|" + roles.stream().sorted().collect(Collectors.joining(","))
                + "|" + (ssoCenter ? "sso" : (resolvedCenter == null ? "" : resolvedCenter));
        return cache.computeIfAbsent(cacheKey, ignored -> load(key, roles, resolvedCenter, ssoCenter));
    }

    private RstPrincipal load(String ccgid, Set<String> roles, String center, boolean ssoCenter) {
        String displayName = workforce.findDisplayName(ccgid).orElse(null);
        if (displayName == null) {
            displayName = "Dev User " + ccgid;
            log.warn(
                    "CCG ID {} not found in the active organization data; using synthetic display name for dev login",
                    ccgid);
        }
        String email = ccgid.toLowerCase(Locale.ROOT) + "@dev.local";
        String resolvedCenter = resolveCenter(ccgid, roles, center, ssoCenter);
        log.info(
                "Dev identity ready: ccgid={} name={} roles={} center={}",
                ccgid,
                displayName,
                roles,
                resolvedCenter);
        return new RstPrincipal(ccgid, displayName, email, roles, Set.of("TIMESHEET", "SELF"), resolvedCenter);
    }

    /**
     * SSO puts a center on LTH and on a Timesheet user. Governance and Admin have none.
     * A pinned seat role still honors a requested center.
     */
    private String resolveCenter(String ccgid, Set<String> roles, String center, boolean ssoCenter) {
        if (!ssoCenter) {
            if (center != null && !center.isBlank()) {
                return center.trim();
            }
            return workforce.findActiveCenter(ccgid).orElse(null);
        }
        if (!LoginRoles.needsCenter(roles)) {
            return null;
        }
        return workforce.findActiveCenter(ccgid).orElse(null);
    }
}
