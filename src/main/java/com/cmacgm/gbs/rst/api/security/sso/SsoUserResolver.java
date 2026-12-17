package com.cmacgm.gbs.rst.api.security.sso;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadConfigService;
import com.cmacgm.gbs.rst.api.domainhead.application.LthSeatSync;
import com.cmacgm.gbs.rst.api.security.LoginIdentity;
import com.cmacgm.gbs.rst.api.security.LoginRoles;
import com.cmacgm.gbs.rst.api.security.RstCenters;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Builds an {@link RstPrincipal} from a validated Azure ID token.
 * {@code USER} is ignored. LTH, Governance, and Admin combine with Supervisor,
 * Sr Manager, and Domain Head from the Daily seat, and with Center Roles.
 * Agent is only the person who has none of those roles.
 */
@Component
@Profile({"dev", "uat", "pre", "prod"})
@ConditionalOnProperty(name = "app.security.dev-identity.override-enabled", havingValue = "false", matchIfMissing = true)
public class SsoUserResolver {

    private final WorkforceRead workforce;
    private final SsoProperties properties;
    private final DomainHeadConfigService domainHeads;
    private final LthSeatSync lthSeats;

    /**
     * @param workforce ACTIVE organization seats and people
     * @param properties current SSO env
     * @param domainHeads Center Roles CDH / LTH assignments
     * @param lthSeats writes the Center's one LTH seat after a successful login
     */
    public SsoUserResolver(
            WorkforceRead workforce,
            SsoProperties properties,
            DomainHeadConfigService domainHeads,
            LthSeatSync lthSeats) {
        this.workforce = workforce;
        this.properties = properties;
        this.domainHeads = domainHeads;
        this.lthSeats = lthSeats;
    }

    /**
     * @param jwt validated ID token
     * @return product principal
     */
    public RstPrincipal resolve(Jwt jwt) {
        String ccgid = firstClaim(jwt, "CCGID", "ccgid");
        if (ccgid == null) {
            throw new SsoException("sso-ccgid-missing", "CCGID is missing from the sign-in token.");
        }
        ccgid = ccgid.trim().toUpperCase(Locale.ROOT);
        Set<String> ssoNames = SsoRoleParser.parseNames(roleClaims(jwt), properties.env());
        String tokenName = firstClaim(jwt, "name", "preferred_username");
        String tokenEmail = firstClaim(jwt, "email", "preferred_username");
        LoginIdentity.Snapshot identity = LoginIdentity.load(workforce, domainHeads, ccgid, ssoNames);
        if (identity.roles().isEmpty()) {
            throw new SsoException(
                    "sso-timesheet-missing",
                    "CCGID is not in the active organization data.");
        }
        String center = null;
        if (LoginRoles.needsCenter(identity.roles())) {
            center = RstCenters.canonicalize(identity.rawCenter());
            if (center == null) {
                throw new SsoException(
                        "sso-center-invalid",
                        "Center is missing or is not a known GBS Center.");
            }
        }
        boolean ssoLth = ssoNames.contains("LTH");
        if (ssoLth || identity.roles().contains(RstRoles.LOCAL_TRANSFORMATION_HEAD)) {
            lthSeats.syncOnLogin(ccgid, ssoLth);
        }
        return new RstPrincipal(
                ccgid,
                firstNonBlank(identity.displayName(), tokenName),
                firstNonBlank(identity.email(), tokenEmail),
                identity.roles(),
                Set.of(),
                center);
    }

    private static List<String> roleClaims(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        if (roles != null && !roles.isEmpty()) {
            return roles;
        }
        String single = jwt.getClaimAsString("roles");
        if (single == null || single.isBlank()) {
            return List.of();
        }
        List<String> one = new ArrayList<>(1);
        one.add(single);
        return one;
    }

    private static String firstClaim(Jwt jwt, String first, String second) {
        return firstNonBlank(jwt.getClaimAsString(first), jwt.getClaimAsString(second));
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first.trim();
        }
        return second == null || second.isBlank() ? null : second.trim();
    }
}
