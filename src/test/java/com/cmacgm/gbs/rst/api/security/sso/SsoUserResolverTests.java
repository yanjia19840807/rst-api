package com.cmacgm.gbs.rst.api.security.sso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.domainhead.application.DomainHeadConfigService;
import com.cmacgm.gbs.rst.api.domainhead.application.LthSeatSync;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

@ExtendWith(MockitoExtension.class)
class SsoUserResolverTests {

    @Mock
    private WorkforceRead workforce;

    @Mock
    private DomainHeadConfigService domainHeads;

    @Mock
    private LthSeatSync lthSeats;

    @Test
    void emptyRolesDefaultToTheTimesheetUser() {
        when(workforce.findActiveProductSeat("S00596242"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("AGENT"), "GBS CHINA", "ZHANG Baron", "baron@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00596242",
                List.of(),
                "ZHANG Baron",
                "baron@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactly(RstRoles.AGENT);
        assertThat(principal.center()).isEqualTo("GBS CHINA");
    }

    @Test
    void emptyRolesStillRequireATimesheetPerson() {
        when(workforce.findActiveProductSeat("S009")).thenReturn(Optional.empty());
        when(workforce.findActivePerson("S009")).thenReturn(Optional.empty());
        SsoUserResolver resolver = resolver("UAT");

        assertThatThrownBy(() -> resolver.resolve(token(
                        "S009",
                        List.of(),
                        "Missing",
                        "m@cma-cgm.com",
                        null)))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-timesheet-missing");
    }

    @Test
    void userReadsTimesheetSeat() {
        when(workforce.findActiveProductSeat("S00596242"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("SUPERVISOR"), "GBS INDIA", "WU Bertie", "GSC.BERWU@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00596242",
                List.of("CMACGM_APP_RST_USER_UAT"),
                "WU Bertie",
                "GSC.BERWU@cma-cgm.com",
                null));

        assertThat(principal.ccgid()).isEqualTo("S00596242");
        assertThat(principal.roles()).containsExactly(RstRoles.SUPERVISOR);
        assertThat(principal.center()).isEqualTo("GBS INDIA");
        assertThat(principal.displayName()).isEqualTo("WU Bertie");
    }

    @Test
    void userKeepsBothTimesheetRolesOnADualHatSeat() {
        when(workforce.findActiveProductSeat("S00596242"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("SUPERVISOR", "SR_MANAGER"), "GBS INDIA", "WU Bertie", "GSC.BERWU@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00596242",
                List.of("CMACGM_APP_RST_USER_UAT"),
                "WU Bertie",
                "GSC.BERWU@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactlyInAnyOrder(RstRoles.SUPERVISOR, RstRoles.SR_MANAGER);
    }

    @Test
    void localTransformationHeadUsesOrgPersonCenter() {
        when(workforce.findActivePerson("S001")).thenReturn(Optional.of(person(
                "S001", "GBS PHILIPPINES", "LTH One", "lth@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S001",
                List.of("CMACGM_APP_RST_LTH_UAT"),
                "LTH One",
                "lth@cma-cgm.com",
                "GBS INDIA"));

        assertThat(principal.roles()).containsExactly(RstRoles.LOCAL_TRANSFORMATION_HEAD);
        assertThat(principal.center()).isEqualTo("GBS PHILIPPINES");
    }

    @Test
    void governanceAndAdminHaveNoCenter() {
        SsoUserResolver resolver = resolver("PROD");

        assertThat(resolver.resolve(token(
                        "S002",
                        List.of("CMACGM_APP_RST_GOVERNANCE_PROD"),
                        "Gov",
                        "gov@cma-cgm.com",
                        null))
                .roles())
                .containsExactly(RstRoles.GOVERNANCE);
        assertThat(resolver.resolve(token(
                        "S003",
                        List.of("CMACGM_APP_RST_ADMIN_PROD"),
                        "Admin",
                        "admin@cma-cgm.com",
                        "GBS INDIA"))
                .center())
                .isNull();
    }

    @Test
    void userAssignedAsCdhWithoutTimesheetSeatGetsDomainHead() {
        when(workforce.findActiveProductSeat("S00683842")).thenReturn(Optional.empty());
        when(domainHeads.isAssignedCdh("S00683842")).thenReturn(true);
        when(workforce.findActivePerson("S00683842")).thenReturn(Optional.of(person(
                "S00683842", "GBS CHINA", "HE Allen", "allen@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00683842",
                List.of("CMACGM_APP_RST_USER_UAT"),
                "HE Allen",
                "allen@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactly(RstRoles.DOMAIN_HEAD);
        assertThat(principal.center()).isEqualTo("GBS CHINA");
        assertThat(principal.displayName()).isEqualTo("HE Allen");
    }

    @Test
    void userAssignedAsLthWithoutTimesheetSeatGetsLocalTransformationHead() {
        when(workforce.findActiveProductSeat("S00690001")).thenReturn(Optional.empty());
        when(domainHeads.isAssignedLth("S00690001")).thenReturn(true);
        when(workforce.findActivePerson("S00690001")).thenReturn(Optional.of(person(
                "S00690001", "GBS CHINA", "LTH Config", "lthcfg@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00690001",
                List.of("CMACGM_APP_RST_USER_UAT"),
                "LTH Config",
                "lthcfg@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactly(RstRoles.LOCAL_TRANSFORMATION_HEAD);
        assertThat(principal.center()).isEqualTo("GBS CHINA");
        assertThat(principal.displayName()).isEqualTo("LTH Config");
    }

    @Test
    void userKeepsTimesheetRoleAndCenterRolesLthTogether() {
        when(workforce.findActiveProductSeat("S00596242"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("SUPERVISOR"), "GBS INDIA", "WU Bertie", "GSC.BERWU@cma-cgm.com")));
        when(domainHeads.isAssignedLth("S00596242")).thenReturn(true);
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00596242",
                List.of("CMACGM_APP_RST_USER_UAT"),
                "WU Bertie",
                "GSC.BERWU@cma-cgm.com",
                null));

        assertThat(principal.roles())
                .containsExactlyInAnyOrder(RstRoles.SUPERVISOR, RstRoles.LOCAL_TRANSFORMATION_HEAD);
    }

    @Test
    void namedSsoRolesStayWhenThePersonIsNotInTheOrganization() {
        when(workforce.findActiveProductSeat("S00596242")).thenReturn(Optional.empty());
        when(workforce.findActivePerson("S00596242")).thenReturn(Optional.empty());
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00596242",
                List.of(
                        "CMACGM_APP_RST_USER_UAT",
                        "CMACGM_APP_RST_GOVERNANCE_UAT",
                        "CMACGM_APP_RST_ADMIN_UAT"),
                "WU Bertie",
                "GSC.BERWU@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactlyInAnyOrder(RstRoles.GOVERNANCE, RstRoles.ADMIN);
        assertThat(principal.center()).isNull();
    }

    @Test
    void ssoLthSuppressesAnAgentSeat() {
        when(workforce.findActiveProductSeat("S00683842"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("AGENT"), "GBS CHINA", "HE Allen", "allen@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00683842",
                List.of("CMACGM_APP_RST_USER_UAT", "CMACGM_APP_RST_LTH_UAT"),
                "HE Allen",
                "allen@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactly(RstRoles.LOCAL_TRANSFORMATION_HEAD);
        assertThat(principal.center()).isEqualTo("GBS CHINA");
    }

    @Test
    void ssoLthKeepsSrManagerAndDropsAgent() {
        when(workforce.findActiveProductSeat("S00770342"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("AGENT", "SUPERVISOR", "SR_MANAGER"),
                        "GBS CHINA",
                        "CHENG Elodie",
                        "elodie@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00770342",
                List.of("CMACGM_APP_RST_LTH_UAT"),
                "CHENG Elodie",
                "elodie@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactlyInAnyOrder(
                RstRoles.LOCAL_TRANSFORMATION_HEAD, RstRoles.SUPERVISOR, RstRoles.SR_MANAGER);
        assertThat(principal.roles()).doesNotContain(RstRoles.AGENT);
    }

    @Test
    void governancePlusCenterLthIsBothAndNotAgent() {
        when(workforce.findActiveProductSeat("HO001"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("AGENT"), "GBS CHINA", "Head Office", "ho@cma-cgm.com")));
        when(domainHeads.isAssignedLth("HO001")).thenReturn(true);
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "HO001",
                List.of("CMACGM_APP_RST_GOVERNANCE_UAT"),
                "Head Office",
                "ho@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactlyInAnyOrder(
                RstRoles.GOVERNANCE, RstRoles.LOCAL_TRANSFORMATION_HEAD);
        assertThat(principal.center()).isEqualTo("GBS CHINA");
    }

    @Test
    void centerRolesLthOnAnAgentSeatIsLthOnly() {
        when(workforce.findActiveProductSeat("S00683842"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("AGENT"), "GBS CHINA", "HE Allen", "allen@cma-cgm.com")));
        when(domainHeads.isAssignedLth("S00683842")).thenReturn(true);
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00683842",
                List.of(),
                "HE Allen",
                "allen@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactly(RstRoles.LOCAL_TRANSFORMATION_HEAD);
    }

    @Test
    void centerRolesDomainHeadOnAnAgentSeatIsDomainHeadOnly() {
        when(workforce.findActiveProductSeat("S00683842"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("AGENT"), "GBS CHINA", "HE Allen", "allen@cma-cgm.com")));
        when(domainHeads.isAssignedCdh("S00683842")).thenReturn(true);
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00683842",
                List.of(),
                "HE Allen",
                "allen@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactly(RstRoles.DOMAIN_HEAD);
    }

    @Test
    void managementSeatDropsAgent() {
        when(workforce.findActiveProductSeat("S00770342"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("AGENT", "SUPERVISOR", "SR_MANAGER"),
                        "GBS CHINA",
                        "CHENG Elodie",
                        "elodie@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S00770342",
                List.of(),
                "CHENG Elodie",
                "elodie@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactlyInAnyOrder(RstRoles.SUPERVISOR, RstRoles.SR_MANAGER);
    }

    @Test
    void userPlusAdminSurvivesMissingTimesheetSeat() {
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S009",
                List.of("CMACGM_APP_RST_USER_UAT", "CMACGM_APP_RST_ADMIN_UAT"),
                "Admin Dual",
                "admin@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactly(RstRoles.ADMIN);
        assertThat(principal.center()).isNull();
        assertThat(principal.displayName()).isEqualTo("Admin Dual");
    }

    @Test
    void directLthAndGovernanceUsesOrgPersonCenter() {
        when(workforce.findActivePerson("S001")).thenReturn(Optional.of(person(
                "S001", "GBS PHILIPPINES", "LTH Gov", "lthgov@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S001",
                List.of(
                        "CMACGM_APP_RST_LTH_UAT",
                        "CMACGM_APP_RST_GOVERNANCE_UAT"),
                "LTH Gov",
                "lthgov@cma-cgm.com",
                null));

        assertThat(principal.roles())
                .containsExactlyInAnyOrder(RstRoles.LOCAL_TRANSFORMATION_HEAD, RstRoles.GOVERNANCE);
        assertThat(principal.center()).isEqualTo("GBS PHILIPPINES");
    }

    @Test
    void userMissingFromTimesheetIsRejected() {
        when(workforce.findActiveProductSeat("S009")).thenReturn(Optional.empty());
        SsoUserResolver resolver = resolver("UAT");

        assertThatThrownBy(() -> resolver.resolve(token(
                        "S009",
                        List.of("CMACGM_APP_RST_USER_UAT"),
                        "Missing",
                        "m@cma-cgm.com",
                        null)))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-timesheet-missing");
    }

    @Test
    void employeeInTheDailyWithNoManagementRoleIsAgent() {
        when(workforce.findActiveProductSeat("S010"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("ADMIN"), "GBS INDIA", "Wrong", "w@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        var principal = resolver.resolve(token(
                "S010",
                List.of("CMACGM_APP_RST_USER_UAT"),
                "Wrong",
                "w@cma-cgm.com",
                null));

        assertThat(principal.roles()).containsExactly(RstRoles.AGENT);
        assertThat(principal.center()).isEqualTo("GBS INDIA");
    }

    @Test
    void userTimesheetCenterMustBeCanonical() {
        when(workforce.findActiveProductSeat("S011"))
                .thenReturn(Optional.of(new TimesheetReadService.ProductSeat(
                        Set.of("AGENT"), "Kuala Lumpur", "Agent", "a@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        assertThatThrownBy(() -> resolver.resolve(token(
                        "S011",
                        List.of("CMACGM_APP_RST_USER_UAT"),
                        "Agent",
                        "a@cma-cgm.com",
                        null)))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-center-invalid");
    }

    @Test
    void missingCcgidIsRejected() {
        SsoUserResolver resolver = resolver("UAT");

        assertThatThrownBy(() -> resolver.resolve(token(
                        null,
                        List.of("CMACGM_APP_RST_USER_UAT"),
                        "No Id",
                        "n@cma-cgm.com",
                        null)))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-ccgid-missing");
    }

    @Test
    void lthWithoutOrgPersonIsRejected() {
        when(workforce.findActivePerson("S001")).thenReturn(Optional.empty());
        SsoUserResolver resolver = resolver("UAT");

        assertThatThrownBy(() -> resolver.resolve(token(
                        "S001",
                        List.of("CMACGM_APP_RST_LTH_UAT"),
                        "LTH One",
                        "lth@cma-cgm.com",
                        "GBS PHILIPPINES")))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-center-invalid");
    }

    @Test
    void unknownLthPersonCenterIsRejected() {
        when(workforce.findActivePerson("S001")).thenReturn(Optional.of(person(
                "S001", "Kuala Lumpur", "LTH One", "lth@cma-cgm.com")));
        SsoUserResolver resolver = resolver("UAT");

        assertThatThrownBy(() -> resolver.resolve(token(
                        "S001",
                        List.of("CMACGM_APP_RST_LTH_UAT"),
                        "LTH One",
                        "lth@cma-cgm.com",
                        "GBS PHILIPPINES")))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-center-invalid");
    }

    private SsoUserResolver resolver(String env) {
        return new SsoUserResolver(workforce, properties(env), domainHeads, lthSeats);
    }

    private static OrgPerson person(String ccgid, String center, String name, String email) {
        return OrgPerson.create(UUID.randomUUID(), ccgid, ccgid, center, name, email, null);
    }

    private static SsoProperties properties(String env) {
        return new SsoProperties(
                "9d314297-75dc-4329-8f94-a66489b4b9bb",
                "client",
                "secret",
                "https://gbs-rst-uat.cma-cgm.com/api/sso/callback",
                env);
    }

    private static Jwt token(String ccgid, List<String> roles, String name, String email, String center) {
        var builder = Jwt.withTokenValue("id-token")
                .header("alg", "none")
                .issuer("https://login.microsoftonline.com/9d314297-75dc-4329-8f94-a66489b4b9bb/v2.0")
                .subject("sub")
                .issuedAt(Instant.parse("2026-09-10T00:00:00Z"))
                .expiresAt(Instant.parse("2026-09-10T01:00:00Z"))
                .claim("roles", roles)
                .claim("name", name)
                .claim("email", email);
        if (ccgid != null) {
            builder.claim("CCGID", ccgid);
        }
        if (center != null) {
            builder.claim("center", center);
        }
        return builder.build();
    }
}
