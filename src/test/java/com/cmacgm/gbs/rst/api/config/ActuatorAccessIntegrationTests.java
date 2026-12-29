package com.cmacgm.gbs.rst.api.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ActuatorAccessIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthStatusStaysPublicAndHidesDetailsFromNonAdmin() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mockMvc.perform(supervisor(get("/actuator/health")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void adminSeesHealthDetailsAndInfo() throws Exception {
        mockMvc.perform(admin(get("/actuator/health")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.db.status").value("UP"));
        mockMvc.perform(admin(get("/actuator/info")))
                .andExpect(status().isOk());
        mockMvc.perform(admin(get("/actuator")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$._links.health").exists())
                .andExpect(jsonPath("$._links.info").exists());
    }

    @Test
    void supervisorCannotOpenAdminActuatorEndpoints() throws Exception {
        mockMvc.perform(supervisor(get("/actuator/info")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Access denied"));
        mockMvc.perform(supervisor(get("/actuator")))
                .andExpect(status().isForbidden());
        mockMvc.perform(supervisor(get("/actuator/metrics")))
                .andExpect(status().isForbidden());
    }

    private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-Ccgid", "ADMIN001").header("X-Dev-Role", "ADMIN");
    }

    private static MockHttpServletRequestBuilder supervisor(MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-Ccgid", "SUPERVISOR001").header("X-Dev-Role", "SUPERVISOR");
    }
}
