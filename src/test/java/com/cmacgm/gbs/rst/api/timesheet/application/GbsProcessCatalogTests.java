package com.cmacgm.gbs.rst.api.timesheet.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.process.ProcessProperties;
import org.junit.jupiter.api.Test;

class GbsProcessCatalogTests {

    @Test
    void fromSharePointFieldsKeepsYesIdsAndIgnoresNoAndBlank() {
        GbsProcessCatalog catalog = GbsProcessCatalog.fromSharePointFields(List.of(
                Map.of("ID", "320", "RST Applicability", "Yes", "Domain", "Finance"),
                Map.of("ID", "321", "RST Applicability", "No", "Domain", "Finance"),
                Map.of("ID", "322", "Domain", "Finance"),
                Map.of("ID", "367", "RST Applicability", "YES", "Domain", "Customer Care"),
                Map.of("ID", "497.0", "RST Applicability", "yes", "Domain", "Shipping")));

        assertThat(catalog.rstYesPl3Codes()).containsExactlyInAnyOrder("320", "367", "497");
        assertThat(catalog.applies("320")).isTrue();
        assertThat(catalog.applies("367")).isTrue();
        assertThat(catalog.applies("497")).isTrue();
        assertThat(catalog.applies("321")).isFalse();
        assertThat(catalog.applies("322")).isFalse();
        assertThat(catalog.applies("missing")).isFalse();
        assertThat(catalog.applies("")).isFalse();
    }

    @Test
    void level3NameSuppliesCodeAndKeepsSkpiDomainSpelling() {
        GbsProcessCatalog catalog = GbsProcessCatalog.fromSharePointFields(List.of(
                sharePointRow("4507", "Yes", "PL1", "PL2", "Supplier Qualification - Loi Sapin 2", "Procurement"),
                sharePointRow("768", "Yes", "", "", "Standard Bookings", "Finance"),
                sharePointRow("769", "Yes", "A", "B", "Standard Bookings", "Finance"),
                sharePointRow("321", "No", "A", "B", "Closed Process", "Finance")));

        assertThat(catalog.level3ByName("standard bookings")).isEmpty();
        assertThat(catalog.level3Ambiguous("Standard Bookings")).isTrue();
        assertThat(catalog.level3ByName("Supplier Qualification - Loi Sapin 2"))
                .get()
                .extracting(GbsProcessCatalog.Level3::pl3Code, GbsProcessCatalog.Level3::domain)
                .containsExactly("4507", "Procurement");
        assertThat(catalog.level3ByName("Closed Process")).isEmpty();
        assertThat(catalog.canonicalDomain("FINANCE")).isEqualTo("Finance");
        assertThat(catalog.level3ByName("Standard Bookings".toLowerCase())).isEmpty();
        GbsProcessCatalog.Level3 blankLevels = GbsProcessCatalog.fromSharePointFields(List.of(
                        sharePointRow("768", "Yes", "", "", "Standard Bookings", "Finance")))
                .level3ByName("Standard Bookings")
                .orElseThrow();
        assertThat(blankLevels.pl1()).isEmpty();
        assertThat(blankLevels.pl2()).isEmpty();
    }

    @Test
    void level3DomainAndNameDisambiguatesSharedProcessNames() {
        GbsProcessCatalog catalog = GbsProcessCatalog.fromSharePointFields(List.of(
                sharePointRow("100", "Yes", "Ocean", "Booking", "Shared Name", "Finance"),
                sharePointRow("200", "Yes", "Air", "Docs", "Shared Name", "Customer Care")));

        assertThat(catalog.level3Ambiguous("Shared Name")).isTrue();
        assertThat(catalog.level3ByName("Shared Name")).isEmpty();
        assertThat(catalog.level3Ambiguous("FINANCE", "shared name")).isFalse();
        assertThat(catalog.level3ByDomainAndName("finance", "Shared Name"))
                .get()
                .extracting(
                        GbsProcessCatalog.Level3::pl3Code,
                        GbsProcessCatalog.Level3::pl1,
                        GbsProcessCatalog.Level3::pl2)
                .containsExactly("100", "Ocean", "Booking");
        assertThat(catalog.level3ByDomainAndName("Customer Care", "Shared Name"))
                .get()
                .extracting(GbsProcessCatalog.Level3::pl3Code, GbsProcessCatalog.Level3::pl1)
                .containsExactly("200", "Air");
        assertThat(catalog.level3ByDomainAndName("Procurement", "Shared Name")).isEmpty();
    }

    @Test
    void fromSharePointFieldsAcceptsInternalNames() {
        GbsProcessCatalog catalog = GbsProcessCatalog.fromSharePointFields(List.of(
                Map.of("id", 313, "RSTApplicability", "Yes"),
                Map.of("ID", "321", "RST Applicability", "No"),
                Map.of("id", "497.0", "RST_x0020_Applicability", "YES")));

        assertThat(catalog.rstYesPl3Codes()).containsExactlyInAnyOrder("313", "497");
        assertThat(catalog.applies("313")).isTrue();
        assertThat(catalog.applies("321")).isFalse();
    }

    @Test
    void fromSharePointFieldsReadsSept2022InternalNames() {
        GbsProcessCatalog catalog = GbsProcessCatalog.fromSharePointFields(List.of(Map.of(
                "id", "768",
                "RSTApplicability", "Yes",
                "Level_x0020_3", "Standard Bookings",
                "ProcessLEVEL1DEPT2022", "Service Delivery",
                "ProcessLEVEL2", "Booking",
                "Domain", "Finance")));

        GbsProcessCatalog.Level3 level3 = catalog.level3ByDomainAndName("Finance", "standard bookings")
                .orElseThrow();
        assertThat(level3.pl3Code()).isEqualTo("768");
        assertThat(level3.pl1()).isEqualTo("Service Delivery");
        assertThat(level3.pl2()).isEqualTo("Booking");
        assertThat(level3.domain()).isEqualTo("Finance");
        assertThat(catalog.level3ByName("standard bookings")).contains(level3);
    }

    @Test
    void fromSharePointFieldsRejectsMissingApplicability() {
        assertThatThrownBy(() -> GbsProcessCatalog.fromSharePointFields(List.of(Map.of("id", "313"))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("RST Applicability");
    }

    @Test
    void loadWithoutGraphFailsClearly() {
        ProcessProperties properties = new ProcessProperties();

        assertThatThrownBy(() -> new GbsProcessCatalogSource(properties, null).load())
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Microsoft Graph");
    }

    @Test
    void browseSharePointReadsLevelAndStatus() {
        List<GbsProcessCatalog.BrowseRow> rows = GbsProcessCatalog.browseSharePoint(List.of(
                Map.of(
                        "ID", "320",
                        "RSTApplicability", "Yes",
                        "Level_x0020_3", "AP Helpdesk",
                        "Domain", "Finance",
                        "ProcessLEVEL1DEPT2022", "Procure to pay",
                        "ProcessLEVEL2", "Accounts Payable Helpdesk",
                        "Status", "Active"),
                Map.of("ID", 321, "RSTApplicability", false, "Status", "Inactive")));

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).pl1()).isEqualTo("Procure to pay");
        assertThat(rows.get(0).pl2()).isEqualTo("Accounts Payable Helpdesk");
        assertThat(rows.get(0).rstApplicable()).isTrue();
        assertThat(rows.get(1).applicability()).isEqualTo("No");
        assertThat(rows.get(1).rstApplicable()).isFalse();
    }

    private static Map<String, Object> sharePointRow(
            String id, String applicability, String pl1, String pl2, String level3, String domain) {
        return Map.of(
                "ID", id,
                "RSTApplicability", applicability,
                "ProcessLEVEL1DEPT2022", pl1,
                "ProcessLEVEL2", pl2,
                "Level_x0020_3", level3,
                "Domain", domain);
    }
}
