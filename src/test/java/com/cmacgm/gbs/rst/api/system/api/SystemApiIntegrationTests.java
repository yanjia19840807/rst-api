package com.cmacgm.gbs.rst.api.system.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SystemApiIntegrationTests {

    private static final String BASE = "/api/v1/admin/system";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private MicrosoftGraphService graph;

    @Test
    void onlyAdministratorsMayUseIt() throws Exception {
        mockMvc.perform(supervisor(get(BASE + "/connections"))).andExpect(status().isForbidden());
        mockMvc.perform(supervisor(get(BASE + "/connections/database"))).andExpect(status().isForbidden());
        mockMvc.perform(supervisor(get(BASE + "/overview"))).andExpect(status().isForbidden());
        mockMvc.perform(supervisor(testMail("someone@example.com"))).andExpect(status().isForbidden());
    }

    @Test
    void listsConnectionsAndSaysWhatIsNotUsedHere() throws Exception {
        mockMvc.perform(admin(get(BASE + "/connections")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(7)))
                .andExpect(jsonPath("$.items[0].id").value("database"))
                .andExpect(jsonPath("$.items[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.items[6].status").value("NOT_USED"))
                .andExpect(jsonPath("$.mail.status").value("NOT_USED"));
        mockMvc.perform(admin(get(BASE + "/connections/database")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
        mockMvc.perform(admin(get(BASE + "/connections/nothing"))).andExpect(status().isNotFound());
        mockMvc.perform(admin(testMail("someone@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_USED"));
        mockMvc.perform(admin(testMail("not-an-address"))).andExpect(status().is(422));
        mockMvc.perform(admin(testMail("a@example.com,b@example.com"))).andExpect(status().is(422));
    }

    @Test
    void countsOperationsPerDayInTheReadersTimeZone() throws Exception {
        jdbcTemplate.update("delete from audit_event");
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        LocalDate today = LocalDate.ofInstant(Instant.now(), zone);
        // 00:30 in Shanghai is still the previous day in UTC.
        Instant justAfterMidnight = today.atStartOfDay(zone).toInstant().plus(30, ChronoUnit.MINUTES);
        record(justAfterMidnight);
        record(today.minusDays(29).atStartOfDay(zone).toInstant());
        record(today.minusDays(30).atStartOfDay(zone).toInstant());

        String body = mockMvc.perform(admin(get(BASE + "/overview?zone=Asia/Shanghai")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operations", hasSize(30)))
                .andExpect(jsonPath("$.operations[29].date").value(today.toString()))
                .andExpect(jsonPath("$.operations[29].count").value(1))
                .andExpect(jsonPath("$.operations[0].count").value(1))
                .andExpect(jsonPath("$.appVersion").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(body, "$.builtAt")).isNotBlank();
        mockMvc.perform(admin(get(BASE + "/overview?zone=Nowhere/City"))).andExpect(status().isBadRequest());
        jdbcTemplate.update("delete from audit_event");
    }

    private static MockHttpServletRequestBuilder testMail(String recipient) {
        return post(BASE + "/mail-test")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"recipient\":\"" + recipient + "\"}");
    }

    private void record(Instant at) {
        jdbcTemplate.update(
                "insert into audit_event (id, entity_type, entity_id, action, subject_ccgid, actor_ccgid, "
                        + "occurred_at) values (?, 'REGION', ?, 'UPDATE', 'A', 'A', ?)",
                UUID.randomUUID(), UUID.randomUUID(), Timestamp.from(at));
    }

    private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-Ccgid", "ADMIN001").header("X-Dev-Role", "ADMIN");
    }

    private static MockHttpServletRequestBuilder supervisor(MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-Ccgid", "SUPERVISOR001").header("X-Dev-Role", "SUPERVISOR");
    }
}
