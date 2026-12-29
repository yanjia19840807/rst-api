package com.cmacgm.gbs.rst.api.audit.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Each admin write adds one row, and the Audit page shows it with its name and changes. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAuditIntegrationTests {

    private static final String REGIONS = "/api/v1/admin/regions";
    private static final String CLUSTERS = "/api/v1/clusters";
    private static final String SITES = "/api/v1/source-data/sites";
    private static final String CATEGORIES = "/api/v1/admin/support-categories";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void regionsAndClusters() throws Exception {
        jdbcTemplate.update("insert into customer_country (name) values ('Auditland')");
        String body = "{\"name\":\"%s\",\"countries\":[\"Auditland\"]}";

        String region = shows(post(REGIONS), body.formatted("North"), "REGION", "CREATE", "North", "Auditland");
        mockMvc.perform(admin(get("/api/v1/admin/audit-events")))
                .andExpect(jsonPath("$.items[0].detail.changes", hasSize(1)));
        String regionId = JsonPath.read(region, "$.id");
        shows(put(REGIONS + "/" + regionId), body.formatted("South"), "REGION", "UPDATE", "South", "North");
        addsNothing(put(REGIONS + "/" + regionId), body.formatted("South"));
        shows(delete(REGIONS + "/" + regionId), null, "REGION", "DELETE", "South", "Auditland");

        String cluster = shows(post(CLUSTERS), body.formatted("Mine"), "CLUSTER", "CREATE", "Mine", "Auditland");
        String clusterId = JsonPath.read(cluster, "$.id");
        shows(put(CLUSTERS + "/" + clusterId), body.formatted("Ours"), "CLUSTER", "UPDATE", "Ours", "Mine");
        shows(delete(CLUSTERS + "/" + clusterId), null, "CLUSTER", "DELETE", "Ours", "Auditland");
        jdbcTemplate.update("delete from customer_country where name = 'Auditland'");
    }

    @Test
    void siteMappingsAndCenterSource() throws Exception {
        String body = "{\"gbsSite\":\"AUDIT OFFICE\",\"siteCode\":\"%s\",\"center\":\"GBS CHINA\"}";
        shows(put(SITES), body.formatted("CNCKG"), "SITE_MAPPING", "CREATE", "AUDIT OFFICE", "CNCKG");
        shows(put(SITES), body.formatted("CNSHA"), "SITE_MAPPING", "UPDATE", "AUDIT OFFICE", "CNSHA");
        addsNothing(put(SITES), body.formatted("CNSHA"));
        shows(delete(SITES + "/AUDIT OFFICE"), null, "SITE_MAPPING", "DELETE", "AUDIT OFFICE", "CNSHA");

        String center = "/api/v1/source-data/centers/GBS CHINA";
        jdbcTemplate.update("delete from center_source where center = 'GBS CHINA'");
        jdbcTemplate.update("""
                insert into center_source (center, source_mode, pending_org_ready, pending_kpi_ready)
                values ('GBS CHINA', 'TIMESHEET', false, false)
                """);
        shows(put(center), "{\"mode\":\"MYHR_SKPI\"}", "CENTER_SOURCE", "UPDATE", "GBS CHINA", "MyHR + SKPI");
        addsNothing(put(center), "{\"mode\":\"MYHR_SKPI\"}");
        jdbcTemplate.update("delete from center_source where center = 'GBS CHINA'");
    }

    @Test
    void categoriesAlertRecipientsAndMailPreferences() throws Exception {
        String first = shows(post(CATEGORIES), "{\"name\":\"Audit A\"}",
                "SUPPORT_CATEGORY", "CREATE", "Audit A", null);
        String id = JsonPath.read(first, "$.id");
        Integer order = JsonPath.read(first, "$.displayOrder");
        shows(put(CATEGORIES + "/" + id), "{\"name\":\"Audit B\",\"displayOrder\":" + order + "}",
                "SUPPORT_CATEGORY", "UPDATE", "Audit B", "Audit A");
        shows(delete(CATEGORIES + "/" + id), null, "SUPPORT_CATEGORY", "DELETE", "Audit B", null);

        String alert = "/api/v1/timesheet/sync/alert";
        jdbcTemplate.update("delete from source_alert");
        shows(put(alert), "{\"enabled\":true,\"recipients\":[\"ops@cma-cgm.com\"]}",
                "SYNC_ALERT", "UPDATE", "Sync failure alert", "ops@cma-cgm.com");
        addsNothing(put(alert), "{\"enabled\":true,\"recipients\":[\"ops@cma-cgm.com\"]}");
        jdbcTemplate.update("delete from source_alert");

        shows(put("/api/v1/me/mail-preferences"),
                "{\"types\":[{\"id\":\"timesheet.sync.failed\",\"enabled\":true}]}",
                "MAIL_PREFERENCE", "UPDATE", "ADMIN001", "On");
        jdbcTemplate.update("delete from mail_preference where ccgid = 'ADMIN001'");
    }

    private String shows(
            MockHttpServletRequestBuilder request, String body, String type, String action, String object, String text)
            throws Exception {
        String response = write(request, body);
        var page = mockMvc.perform(admin(get("/api/v1/admin/audit-events")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].entityType").value(type))
                .andExpect(jsonPath("$.items[0].action").value(action))
                .andExpect(jsonPath("$.items[0].objectLabel").value(object));
        if (text != null) {
            page.andExpect(jsonPath("$.items[0].detail.changes[*]").value(
                    org.hamcrest.Matchers.hasToString(containsString(text))));
        }
        return response;
    }

    private void addsNothing(MockHttpServletRequestBuilder request, String body) throws Exception {
        write(request, body);
        mockMvc.perform(admin(get("/api/v1/admin/audit-events"))).andExpect(jsonPath("$.items", hasSize(0)));
    }

    private String write(MockHttpServletRequestBuilder request, String body) throws Exception {
        jdbcTemplate.update("delete from audit_event");
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(admin(request)).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
    }

    private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-Ccgid", "ADMIN001").header("X-Dev-Role", "ADMIN");
    }
}
