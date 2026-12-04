package com.cmacgm.gbs.rst.api.security.dev;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadConfigService;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;

/**
 * Resolves a configured CCGID into an {@link RstPrincipal} without persisting a local user row.
 * Display names are taken from the active organization data when available.
 */
@Service
@Profile({"uat", "test"})
@ConditionalOnProperty(name = "app.security.dev-identity.override-enabled", havingValue = "true")
public class DevIdentityService {

    private static final Logger log = LoggerFactory.getLogger(DevIdentityService.class);

    private final WorkforceRead workforce;
    private final DomainHeadConfigService domainHeads;
    private final ConcurrentHashMap<String, RstPrincipal> cache = new ConcurrentHashMap<>();

    public DevIdentityService(WorkforceRead workforce, DomainHeadConfigService domainHeads) {
        this.workforce = workforce;
        this.domainHeads = domainHeads;
    }

    /**
     * ACTIVE Daily seat roles for a person. Used when a dev login names a CCGID and no role.
     *
     * @param ccgid identity
     * @return AGENT / SUPERVISOR / SR_MANAGER / DOMAIN_HEAD / LOCAL_TRANSFORMATION_HEAD
     *         held by the person (Timesheet seat and/or Center Roles)
     */
    public Set<String> timesheetRoles(String ccgid) {
        Set<String> roles = workforce.findActiveProductSeat(ccgid)
                .map(TimesheetReadService.ProductSeat::roleTypes)
                .orElse(Set.of());
        Set<String> allowed = new LinkedHashSet<>();
        for (String role : roles) {
            if (role != null && DevRoles.ALL.contains(role)) {
                allowed.add(role);
            }
        }
        if (domainHeads.isAssignedCdh(ccgid)) {
            allowed.add(RstRoles.DOMAIN_HEAD);
        }
        if (domainHeads.isAssignedLth(ccgid)) {
            allowed.add(RstRoles.LOCAL_TRANSFORMATION_HEAD);
        }
        if (allowed.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "dev-identity-roles-missing",
                    "CCGID has no active organization role or Center Roles CDH/LTH assignment.");
        }
        return Set.copyOf(allowed);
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
        boolean seat = false;
        boolean lth = false;
        for (String role : roles) {
            if (RstRoles.TIMESHEET_USER_ROLES.contains(role)) {
                seat = true;
            }
            if (RstRoles.LOCAL_TRANSFORMATION_HEAD.equals(role)) {
                lth = true;
            }
        }
        if (!seat && !lth) {
            return null;
        }
        return workforce.findActiveCenter(ccgid).orElse(null);
    }
}
