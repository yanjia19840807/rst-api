package com.cmacgm.gbs.rst.api.exercise.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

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
class ExerciseSubmittedDetailsApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void submittedDetailsAcceptsJsonAndRejectsHtml() throws Exception {
        UUID exerciseId = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/exercises/{id}/submitted-details", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/exercises/{id}/submitted-details", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotAcceptable());
    }

    @Test
    void submitAcceptsJsonAndRejectsHtml() throws Exception {
        UUID exerciseId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/exercises/{id}/submit", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/exercises/{id}/submit", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_HTML)
                        .content("{}"))
                .andExpect(status().isNotAcceptable());
    }
}
