package com.cmacgm.gbs.rst.api.admin.backup.api;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DatabaseBackupApiIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void supervisorCannotDownload() throws Exception {
        mockMvc.perform(get("/api/v1/admin/database-backup")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminOnNonPostgreSQLIsRejectedBeforeADownload() throws Exception {
        mockMvc.perform(get("/api/v1/admin/database-backup")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/backup-requires-postgresql"));
    }
}
