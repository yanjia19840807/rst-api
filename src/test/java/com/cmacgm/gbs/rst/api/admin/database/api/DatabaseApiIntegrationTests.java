package com.cmacgm.gbs.rst.api.admin.database.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DatabaseApiIntegrationTests {

    private static final String PATH = "/api/v1/admin/database";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void supervisorCannotBackUpOrRestore() throws Exception {
        mockMvc.perform(get(PATH + "/backup")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(PATH + "/restore/undo").param("confirm", "UAT")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminOnNonPostgreSQLIsRejectedBeforeADownload() throws Exception {
        mockMvc.perform(get(PATH + "/backup").with(user("admin").roles("ADMIN")))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/backup-requires-postgresql"));
    }

    @Test
    void restoreIsOffUnlessTheEnvironmentTurnsItOn() throws Exception {
        mockMvc.perform(get(PATH).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.restoreEnabled").value(false));
        mockMvc.perform(post(PATH + "/restore/inspect").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content(new byte[] {1}))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://rst.cmacgm.com/problems/restore-disabled"));
    }
}
