package com.cmacgm.gbs.rst.api.security.sso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class SsoRoleParserTests {

    @Test
    void parsesCanonicalNames() {
        assertThat(SsoRoleParser.parse("CMACGM_APP_RST_USER_UAT", "UAT"))
                .isEqualTo(new SsoRoleParser.Parsed("USER", "UAT"));
        assertThat(SsoRoleParser.parse("CMACGM_APP_RST_LTH_UAT", "PRE"))
                .isEqualTo(new SsoRoleParser.Parsed("LTH", "UAT"));
        assertThat(SsoRoleParser.parse("CMACGM_APP_RST_GOVERNANCE", "prod"))
                .isEqualTo(new SsoRoleParser.Parsed("GOVERNANCE", "PROD"));
        assertThat(SsoRoleParser.parse("CMACGM_APP_RST_ADMIN_UAT", "UAT"))
                .isEqualTo(new SsoRoleParser.Parsed("ADMIN", "UAT"));
        assertThat(SsoRoleParser.parse("CMACGM_APP_RST_ADMIN_DEV", "DEV"))
                .isEqualTo(new SsoRoleParser.Parsed("ADMIN", "DEV"));
    }

    @Test
    void rejectsEnvMismatchAndUnknownName() {
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_ADMIN", "UAT"))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_ADMIN_UAT", "PROD"))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_LTH_PRE", "PRE"))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-role-invalid");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_GOVERNANCE_PROD", "PROD"))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-role-invalid");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_LOCAL_TRANSFORMATION_HEAD_UAT", "UAT"))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-role-invalid");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_ADMIN_SIT", "SIT"))
                .isInstanceOf(SsoException.class);
    }

    @Test
    void parseNamesUnionsMatchingEnvAndSkipsWrongEnvAndNoise() {
        assertThat(SsoRoleParser.parseNames(
                        List.of(
                                "OtherApp.Role",
                                "CMACGM_APP_RST_USER_UAT",
                                "CMACGM_APP_RST_ADMIN",
                                "CMACGM_APP_RST_GOVERNANCE_UAT",
                                "CMACGM_APP_RST_LTH_UAT"),
                        "UAT"))
                .containsExactlyInAnyOrder("USER", "GOVERNANCE", "LTH");
        assertThat(SsoRoleParser.parseNames(
                        List.of("CMACGM_APP_RST_ADMIN_UAT", "CMACGM_APP_RST_USER"),
                        "PRE"))
                .containsExactly("ADMIN");
        assertThat(SsoRoleParser.parseNames(
                        List.of("CMACGM_APP_RST_GOVERNANCE", "CMACGM_APP_RST_ADMIN_UAT"),
                        "PROD"))
                .containsExactly("GOVERNANCE");
    }

    @Test
    void parseNamesFailsWhenOnlyWrongEnvRemains() {
        assertThatThrownBy(() -> SsoRoleParser.parseNames(
                        List.of("CMACGM_APP_RST_ADMIN", "CMACGM_APP_RST_USER_DEV"), "UAT"))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parseNames(
                        List.of("CMACGM_APP_RST_USER_UAT"), "PROD"))
                .isInstanceOf(SsoException.class)
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
    }

    @Test
    void parseNamesIsEmptyWhenNoRstRoles() {
        assertThat(SsoRoleParser.parseNames(List.of("Some.Other.Role"), "UAT")).isEmpty();
        assertThat(SsoRoleParser.parseNames(List.of(), "UAT")).isEmpty();
        assertThat(SsoRoleParser.parseNames(null, "UAT")).isEmpty();
    }

    @Test
    void preAcceptsOnlyUatSuffix() {
        assertThat(SsoRoleParser.parse("  cmacgm_app_rst_user_uat  ", " pre "))
                .isEqualTo(new SsoRoleParser.Parsed("USER", "UAT"));
        assertThat(SsoRoleParser.parseNames(
                        List.of(
                                "CMACGM_APP_RST_USER_UAT",
                                "CMACGM_APP_RST_LTH_UAT",
                                "CMACGM_APP_RST_GOVERNANCE_UAT",
                                "CMACGM_APP_RST_ADMIN_UAT"),
                        "PRE"))
                .containsExactlyInAnyOrder("USER", "LTH", "GOVERNANCE", "ADMIN");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_USER", "PRE"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_LTH_DEV", "PRE"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parseNames(
                        List.of("CMACGM_APP_RST_ADMIN", "CMACGM_APP_RST_USER_DEV"), "PRE"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
    }

    @Test
    void prodAcceptsOnlyUnsuffixedNames() {
        assertThat(SsoRoleParser.parse(" cmacgm_app_rst_admin ", " PROD "))
                .isEqualTo(new SsoRoleParser.Parsed("ADMIN", "PROD"));
        assertThat(SsoRoleParser.parseNames(
                        List.of(
                                "CMACGM_APP_RST_USER",
                                "CMACGM_APP_RST_LTH",
                                "CMACGM_APP_RST_GOVERNANCE",
                                "CMACGM_APP_RST_ADMIN"),
                        "PROD"))
                .containsExactlyInAnyOrder("USER", "LTH", "GOVERNANCE", "ADMIN");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_USER_UAT", "PROD"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_LTH_DEV", "PROD"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parseNames(
                        List.of("CMACGM_APP_RST_USER_UAT", "CMACGM_APP_RST_ADMIN_DEV"), "PROD"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
    }

    @Test
    void obsoleteSuffixesAreNotRoles() {
        assertThat(SsoRoleParser.tryParse("CMACGM_APP_RST_LTH_PRE")).isEmpty();
        assertThat(SsoRoleParser.tryParse("CMACGM_APP_RST_GOVERNANCE_PROD")).isEmpty();
        assertThat(SsoRoleParser.tryParse("CMACGM_APP_RST_USER_SIT")).isEmpty();
        assertThat(SsoRoleParser.tryParse("CMACGM_APP_RST_ADMIN_PREV")).isEmpty();
        assertThat(SsoRoleParser.parseNames(
                        List.of("CMACGM_APP_RST_LTH_PRE", "CMACGM_APP_RST_USER_PROD"), "PRE"))
                .isEmpty();
        assertThat(SsoRoleParser.parseNames(
                        List.of("CMACGM_APP_RST_GOVERNANCE_PROD", "CMACGM_APP_RST_ADMIN_PRE"), "PROD"))
                .isEmpty();
    }

    @Test
    void matchingRoleWinsOverWrongEnvAndNoise() {
        assertThat(SsoRoleParser.parseNames(
                        Arrays.asList(
                                null,
                                "",
                                "   ",
                                "CMACGM_APP_RST_",
                                "CMACGM_APP_RST_USER_",
                                "CMACGM_APP_RST_USER_UAT_EXTRA",
                                "CMACGM_APP_RST_FOO",
                                "CMACGM_APP_RST_FOO_UAT",
                                "CMACGM_APP_RST_LTH_PRE",
                                "CMACGM_APP_RST_USER",
                                "CMACGM_APP_RST_LTH_UAT",
                                "CMACGM_APP_RST_LTH_UAT"),
                        "PRE"))
                .containsExactly("LTH");
        assertThat(SsoRoleParser.parseNames(
                        Arrays.asList(
                                "OtherApp.Role",
                                "CMACGM_APP_RST_ADMIN_PROD",
                                "CMACGM_APP_RST_USER_UAT",
                                "CMACGM_APP_RST_GOVERNANCE",
                                "cmacgm_app_rst_admin"),
                        "prod"))
                .containsExactlyInAnyOrder("GOVERNANCE", "ADMIN");
    }

    @Test
    void devAndUatDoNotShareThePreOrProdForms() {
        assertThat(SsoRoleParser.parse("CMACGM_APP_RST_USER_DEV", "DEV"))
                .isEqualTo(new SsoRoleParser.Parsed("USER", "DEV"));
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_USER_UAT", "DEV"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_USER", "DEV"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_USER", "UAT"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_USER_DEV", "UAT"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-mismatch");
    }

    @Test
    void missingRoleAndUnknownDeployment() {
        assertThat(SsoRoleParser.tryParse(null)).isEmpty();
        assertThat(SsoRoleParser.tryParse("   ")).isEmpty();
        assertThat(SsoRoleParser.tryParse("CMACGM_APP_RST")).isEmpty();
        assertThat(SsoRoleParser.tryParse("CMACGM_APP_RST_")).isEmpty();
        assertThatThrownBy(() -> SsoRoleParser.parse(null, "PROD"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-role-missing");
        assertThatThrownBy(() -> SsoRoleParser.parse("   ", "PRE"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-role-missing");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_USER", null))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-unconfigured");
        assertThatThrownBy(() -> SsoRoleParser.parse("CMACGM_APP_RST_USER_UAT", "PREV"))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-unconfigured");
        assertThatThrownBy(() -> SsoRoleParser.parseNames(List.of("CMACGM_APP_RST_USER"), " "))
                .extracting(ex -> ((SsoException) ex).code())
                .isEqualTo("sso-env-unconfigured");
    }
}
