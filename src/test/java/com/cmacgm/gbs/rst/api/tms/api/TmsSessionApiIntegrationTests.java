package com.cmacgm.gbs.rst.api.tms.api;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import java.time.Instant;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TmsSessionApiIntegrationTests {

    private static final UUID TOOLKIT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID SUBTASK_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID SUBTASK_ID_2 = UUID.fromString("20000000-0000-0000-0000-000000000002");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void seedAgentAndToolkit() {
        jdbcTemplate.update("delete from tms_pause_interval");
        jdbcTemplate.update("delete from tms_session");
        jdbcTemplate.update("delete from rst_delegation");
        jdbcTemplate.update("delete from task_actor");
        jdbcTemplate.update("delete from process_task");
        jdbcTemplate.update("delete from submission_scope");
        jdbcTemplate.update("delete from process_instance");
        jdbcTemplate.update("delete from validation_result");
        jdbcTemplate.update("delete from slot_simulation_result");
        jdbcTemplate.update("delete from daily_simulation_result");
        jdbcTemplate.update("delete from monthly_sizing_result");
        jdbcTemplate.update("delete from simulation_run");
        jdbcTemplate.update("delete from forecast_point");
        jdbcTemplate.update("delete from forecast_run");
        jdbcTemplate.update("update rst_exercise set official_scenario_id = null");
        jdbcTemplate.update("delete from scenario");
        jdbcTemplate.update("delete from cycle_time_baseline_file");
        jdbcTemplate.update("delete from cycle_time_baseline");
        jdbcTemplate.update("delete from exercise_tms_session");
        jdbcTemplate.update("delete from exercise_volume_slot_input");
        jdbcTemplate.update("delete from exercise_volume_daily_input");
        jdbcTemplate.update("delete from exercise_volume_monthly_input");
        jdbcTemplate.update("delete from data_import_batch");
        jdbcTemplate.update("delete from file_artifact");
        jdbcTemplate.update("delete from exercise_holiday");
        jdbcTemplate.update("delete from exercise_production_support_item");
        jdbcTemplate.update("delete from exercise_team_setup");
        jdbcTemplate.update("delete from exercise_shared_kpi_line");
        jdbcTemplate.update("delete from exercise_subtask");
        jdbcTemplate.update("delete from exercise_toolkit_snapshot");
        jdbcTemplate.update("delete from toolkit_volume_slot");
        jdbcTemplate.update("delete from toolkit_holiday");
        jdbcTemplate.update("delete from toolkit_production_support_item");
        jdbcTemplate.update("delete from toolkit_team_setup");
        jdbcTemplate.update("delete from toolkit_volume_daily");
        jdbcTemplate.update("delete from toolkit_volume_monthly");
        jdbcTemplate.update("delete from rst_exercise");
        jdbcTemplate.update("delete from source_issue");
        jdbcTemplate.update("delete from supervisor_delivery_hc");
        jdbcTemplate.update("delete from supervisor_process");
        jdbcTemplate.update("delete from process_scope");
        jdbcTemplate.update("delete from org_seat");
        jdbcTemplate.update("delete from org_position_parent");
        jdbcTemplate.update("delete from org_position");
        jdbcTemplate.update("delete from org_person");
        jdbcTemplate.update("delete from source_snapshot");
        jdbcTemplate.update("delete from toolkit_shared_kpi_selection");
        jdbcTemplate.update("delete from toolkit_subtask");
        jdbcTemplate.update("delete from toolkit");

        Instant now = Instant.parse("2026-08-05T01:00:00Z");
        jdbcTemplate.update(
                """
                insert into toolkit
                    (id, name, supervisor_position_id, center, domain, pl1, pl2,
                     pl3_name, primary_pl3_code, combine_subtasks_time, reference_required, enabled,
                     is_deleted, owner_ccgid, created_at, version)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, false, true, false, ?, ?, ?)
                """,
                TOOLKIT_ID,
                "Bank Rec Manual Check",
                "POS-SUP-001",
                "GBS INDIA",
                "Finance",
                "Accounting",
                "Record to Report",
                "Bank Reconciliation",
                "BANK_REC",
                false,
                "SUPERVISOR001",
                now,
                0);
        jdbcTemplate.update(
                """
                insert into toolkit_subtask
                    (id, toolkit_id, name, display_order, enabled, is_deleted, version)
                values (?, ?, ?, ?, true, false, ?)
                """,
                SUBTASK_ID,
                TOOLKIT_ID,
                "Manual match",
                1,
                0);
        jdbcTemplate.update(
                """
                insert into toolkit_subtask
                    (id, toolkit_id, name, display_order, enabled, is_deleted, version)
                values (?, ?, ?, ?, true, false, ?)
                """,
                SUBTASK_ID_2,
                TOOLKIT_ID,
                "Exception handling",
                2,
                0);
        jdbcTemplate.update(
                """
                insert into toolkit_shared_kpi_selection
                    (id, toolkit_id, carrier, site, customer_country, is_deleted, version)
                values (?, ?, ?, ?, ?, false, ?)
                """,
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                TOOLKIT_ID,
                "Carrier A",
                "KL",
                "Australia",
                0);
        UUID dailyRunId = UUID.fromString("40000000-0000-0000-0000-000000000001");
        UUID monthlyRunId = UUID.fromString("40000000-0000-0000-0000-000000000002");
        jdbcTemplate.update(
                """
                insert into source_snapshot
                    (id, kind, center, sync_date, attempt_no, status, row_count, started_at, completed_at)
                values (?, 'DAILY', 'GBS INDIA', current_date, 1, 'ACTIVE', 1, ?, ?)
                """,
                dailyRunId,
                now,
                now);
        jdbcTemplate.update(
                """
                insert into source_snapshot
                    (id, kind, center, sync_date, attempt_no, status, row_count, started_at, completed_at)
                values (?, 'MONTHLY', 'GBS INDIA', current_date, 1, 'ACTIVE', 1, ?, ?)
                """,
                monthlyRunId,
                now,
                now);
        jdbcTemplate.update(
                """
                insert into org_person (source_snapshot_id, ccgid, emp_id, name, center)
                values (?, ?, ?, ?, ?)
                """,
                dailyRunId,
                "SUPERVISOR001",
                "SUPERVISOR001",
                "Test Supervisor",
                "GBS INDIA");
        jdbcTemplate.update(
                "insert into org_person (source_snapshot_id, ccgid, emp_id, name, center) values (?, ?, ?, ?, ?)",
                dailyRunId,
                "AGENT001",
                "AGENT001",
                "Test Agent",
                "GBS INDIA");
        jdbcTemplate.update(
                """
                insert into org_position (source_snapshot_id, position_id, role_type)
                values (?, 'POS-SRM-001', 'SR_MANAGER')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into org_position (source_snapshot_id, position_id, role_type)
                values (?, 'POS-SUP-001', 'SUPERVISOR')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into org_position_parent
                    (source_snapshot_id, position_id, role_type, parent_position_id, parent_role_type)
                values (?, 'POS-SUP-001', 'SUPERVISOR', 'POS-SRM-001', 'SR_MANAGER')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into org_position (source_snapshot_id, position_id, role_type)
                values (?, 'POS-AGENT-001', 'AGENT')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into org_position_parent
                    (source_snapshot_id, position_id, role_type, parent_position_id, parent_role_type)
                values (?, 'POS-AGENT-001', 'AGENT', 'POS-SUP-001', 'SUPERVISOR')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into org_seat
                    (source_snapshot_id, ccgid, position_id, role_type)
                values (?, 'SUPERVISOR001', 'POS-SUP-001', 'SUPERVISOR')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into org_seat
                    (source_snapshot_id, ccgid, position_id, role_type)
                values (?, 'AGENT001', 'POS-AGENT-001', 'AGENT')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into process_scope
                    (source_snapshot_id, center, pl3_code, pl3_name, domain, pl1, pl2)
                values (?, 'GBS INDIA', 'BANK_REC', 'Bank Reconciliation',
                        'Finance', 'Accounting', 'Record to Report')
                """,
                monthlyRunId);
        jdbcTemplate.update(
                """
                insert into supervisor_process
                    (source_snapshot_id, supervisor_position_id, pl3_code, center)
                values (?, 'POS-SUP-001', 'BANK_REC', 'GBS INDIA')
                """,
                monthlyRunId);
        jdbcTemplate.update(
                """
                insert into supervisor_delivery_hc
                    (source_snapshot_id, supervisor_position_id, pl3_code, center,
                     carrier, site, customer_country, hc)
                values (?, 'POS-SUP-001', 'BANK_REC', 'GBS INDIA', 'Carrier A', 'KL', 'Australia', 1)
                """,
                monthlyRunId);
    }

    @Test
    void completesTheAgentSessionLifecycle() throws Exception {
        mockMvc.perform(get("/api/v1/toolkits")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(TOOLKIT_ID.toString()));

        String response = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 25,
                                  "reference": "INV-100",
                                  "remarks": "API integration test"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("running"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sessionId = JsonPath.read(response, "$.id");

        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").exists());

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/pause", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("paused"));

        mockMvc.perform(get("/api/v1/tms/sessions/current")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    String body = result.getResponse().getContentAsString().trim();
                    if (!body.isEmpty() && !"null".equals(body)) {
                        throw new AssertionError("Expected no running session, got: " + body);
                    }
                });

        String secondResponse = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 3,
                                  "reference": "INV-101"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("running"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String secondSessionId = JsonPath.read(secondResponse, "$.id");

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/resume", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("running"));

        mockMvc.perform(get("/api/v1/tms/sessions/{id}", secondSessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("paused"));

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/end", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"));

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/resume", secondSessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("running"));

        mockMvc.perform(get("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .queryParam("status", "completed")
                        .queryParam("reference", "INV-100")
                        .queryParam("page", "1")
                        .queryParam("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.items[0].id").value(sessionId));
    }

    @Test
    void allowsStartWhenPausedDocumentKeyExists() throws Exception {
        String response = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 2,
                                  "reference": "INV-100"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sessionId = JsonPath.read(response, "$.id");

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/pause", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "inv-100"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reference").value("inv-100"));
    }

    @Test
    void allowsStartAndEndWhenCompletedDocumentKeyExists() throws Exception {
        String first = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 2,
                                  "reference": "INV-100"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String firstId = JsonPath.read(first, "$.id");

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/end", firstId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk());

        String repeated = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "INV-100"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reference").value("INV-100"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String repeatedId = JsonPath.read(repeated, "$.id");
        mockMvc.perform(post("/api/v1/tms/sessions/{id}/end", repeatedId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk());

        String second = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "INV-OTHER"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String secondId = JsonPath.read(second, "$.id");

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/end", secondId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "INV-100"
                                }
                                """.formatted(SUBTASK_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value("INV-100"))
                .andExpect(jsonPath("$.status").value("completed"));
    }

    @Test
    void rejectsStartWhenToolkitHasATaskAndSubtaskIsMissing() throws Exception {
        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "processedVolume": 1
                                }
                                """.formatted(TOOLKIT_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/subtask-required"));
    }

    @Test
    void rejectsBlankReferenceWhenToolkitRequiresIt() throws Exception {
        jdbcTemplate.update("update toolkit set reference_required = true where id = ?", TOOLKIT_ID);

        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "  "
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/reference-required"));

        String started = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "INV-REQ"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sessionId = JsonPath.read(started, "$.id");

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/pause", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": ""
                                }
                                """.formatted(SUBTASK_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/reference-required"));

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/end", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": ""
                                }
                                """.formatted(SUBTASK_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/reference-required"));

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/end", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "INV-REQ"
                                }
                                """.formatted(SUBTASK_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"));
    }

    @Test
    void rejectsMissingSessionVolume() throws Exception {
        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "reference": "INV-DRAFT"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/validation-error"));
    }

    @Test
    void acceptsVolumeEditsOnEnd() throws Exception {
        String response = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "INV-DRAFT"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("running"))
                .andExpect(jsonPath("$.processedVolume").value(1))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sessionId = JsonPath.read(response, "$.id");

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/end", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "subtaskId": "%s",
                                  "processedVolume": 8,
                                  "reference": "INV-200",
                                  "remarks": "filled before end"
                                }
                                """.formatted(SUBTASK_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"))
                .andExpect(jsonPath("$.processedVolume").value(8))
                .andExpect(jsonPath("$.reference").value("INV-200"))
                .andExpect(jsonPath("$.remarks").value("filled before end"))
                .andExpect(jsonPath("$.subtaskId").value(SUBTASK_ID.toString()));
    }

    @Test
    void endsSessionAfterItsSubtaskIsDeleted() throws Exception {
        String response = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 2,
                                  "reference": "INV-DELETED-TASK"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sessionId = JsonPath.read(response, "$.id");

        jdbcTemplate.update(
                "update toolkit_subtask set is_deleted = true where id = ?",
                SUBTASK_ID);

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/end", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "subtaskId": "%s",
                                  "processedVolume": 2,
                                  "reference": "INV-DELETED-TASK"
                                }
                                """.formatted(SUBTASK_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"))
                .andExpect(jsonPath("$.subtaskId").value(SUBTASK_ID.toString()));
    }

    @Test
    void rejectsFractionalSessionVolume() throws Exception {
        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1.5
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/invalid-volume"));
    }

    @Test
    void rejectsVolumeBelowOne() throws Exception {
        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 0
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/validation-error"));
    }

    @Test
    void supervisorCanDisableCompletedSessionFromAgentList() throws Exception {
        String created = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 4,
                                  "reference": "INV-ENABLE"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sessionId = JsonPath.read(created, "$.id");

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/end", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "subtaskId": "%s",
                                  "processedVolume": 4,
                                  "reference": "INV-ENABLE"
                                }
                                """.formatted(SUBTASK_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        mockMvc.perform(post("/api/v1/tms/sessions/{id}/discard", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/tms/team/sessions/{id}/disable", sessionId)
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"))
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .queryParam("status", "completed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='%s')].enabled".formatted(sessionId)).value(false));

        mockMvc.perform(get("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .queryParam("status", "completed")
                        .queryParam("enabled", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='%s')]".formatted(sessionId)).isEmpty());

        mockMvc.perform(get("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .queryParam("status", "completed")
                        .queryParam("enabled", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='%s')].enabled".formatted(sessionId)).value(false));

        mockMvc.perform(get("/api/v1/tms/team/sessions")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("status", "completed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='%s')].enabled".formatted(sessionId)).value(false));

        mockMvc.perform(get("/api/v1/tms/team/sessions")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("status", "completed")
                        .queryParam("enabled", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='%s')]".formatted(sessionId)).isEmpty());

        mockMvc.perform(post("/api/v1/tms/team/sessions/{id}/enable", sessionId)
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));
    }

    @Test
    void publishesTheTmsOpenApiContract() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/tms/sessions']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/tms/sessions/{id}/pause']").exists());
    }

    @Test
    void freezesAnExerciseForTheDevSupervisor() throws Exception {
        mockMvc.perform(get("/api/v1/timesheet/toolkit-hierarchy")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].supervisorPositionId").value("POS-SUP-001"));

        String response = mockMvc.perform(post("/api/v1/exercises")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "sizingMonth": "2026-09"
                                }
                                """.formatted(TOOLKIT_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.exercise.snapshot.toolkit.name").value("Bank Rec Manual Check"))
                .andExpect(jsonPath("$.exercise.snapshot.subtasks[0].name").value("Manual match"))
                .andReturn().getResponse().getContentAsString();
        String exerciseId = JsonPath.read(response, "$.exercise.id");

        mockMvc.perform(get("/api/v1/exercises/{id}", exerciseId)
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.timesheetSyncDate").exists());
    }

    @Test
    void agentCanViewDisabledAuthorizedToolkitButCannotStart() throws Exception {
        jdbcTemplate.update("update toolkit set enabled = false where id = ?", TOOLKIT_ID);

        mockMvc.perform(get("/api/v1/toolkits")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(TOOLKIT_ID.toString()))
                .andExpect(jsonPath("$[0].enabled").value(false));

        mockMvc.perform(get("/api/v1/toolkits/{id}", TOOLKIT_ID)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 25,
                                  "reference": "INV-DISABLED",
                                  "remarks": ""
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/toolkit-not-found"));
    }

    @Test
    void storesTheAgentsOwnSeatWhenNoDelegationIsUsed() throws Exception {
        String response = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 3,
                                  "reference": "INV-OWN-SEAT"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agentCcgid").value("AGENT001"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sessionNo = JsonPath.read(response, "$.id");
        String positionId = jdbcTemplate.queryForObject(
                "select position_id from tms_session where session_no = ?",
                String.class,
                sessionNo);
        assertEquals("POS-AGENT-001", positionId);
    }

    @Test
    void rejectsStartWhenTheAgentHasNoSeat() throws Exception {
        jdbcTemplate.update("delete from org_seat where ccgid = 'AGENT001'");

        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "INV-NO-SEAT"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/agent-seat-required"));
    }

    @Test
    void rejectsStartWhenTheAgentHasTwoSeats() throws Exception {
        UUID dailyRunId = jdbcTemplate.queryForObject(
                "select id from source_snapshot where kind = 'DAILY' and status = 'ACTIVE'",
                UUID.class);
        jdbcTemplate.update(
                """
                insert into org_position (source_snapshot_id, position_id, role_type)
                values (?, 'POS-AGENT-002', 'AGENT')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into org_position_parent
                    (source_snapshot_id, position_id, role_type, parent_position_id, parent_role_type)
                values (?, 'POS-AGENT-002', 'AGENT', 'POS-SUP-001', 'SUPERVISOR')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into org_seat (source_snapshot_id, ccgid, position_id, role_type)
                values (?, 'AGENT001', 'POS-AGENT-002', 'AGENT')
                """,
                dailyRunId);

        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "INV-TWO-SEATS"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/agent-seat-ambiguous"));
    }

    @Test
    void rejectsStartWhenTheSeatAlreadyHasARunningSession() throws Exception {
        jdbcTemplate.update(
                """
                insert into tms_session
                    (id, session_no, agent_ccgid, position_id, toolkit_id, toolkit_subtask_id,
                     processed_volume, reference, remarks, status, enabled, started_at,
                     running_since, net_duration_seconds, created_at, updated_at, version)
                values (?, 'TMS-OTHER-RUNNING', 'OTHER001', 'POS-AGENT-001', ?, ?,
                        1, 'INV-OTHER', '', 'RUNNING', true, ?, ?, 0, ?, ?, 0)
                """,
                UUID.randomUUID(),
                TOOLKIT_ID,
                SUBTASK_ID,
                Instant.parse("2026-08-05T02:00:00Z"),
                Instant.parse("2026-08-05T02:00:00Z"),
                Instant.parse("2026-08-05T02:00:00Z"),
                Instant.parse("2026-08-05T02:00:00Z"));

        mockMvc.perform(get("/api/v1/tms/sessions/current")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("TMS-OTHER-RUNNING"));

        mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 1,
                                  "reference": "INV-SEAT-BUSY"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/active-session-exists"));
    }

    @Test
    void readsVacantSeatSessionByNumberThroughCoveredPosition() throws Exception {
        UUID dailyRunId = jdbcTemplate.queryForObject(
                "select id from source_snapshot where kind = 'DAILY' and status = 'ACTIVE'",
                UUID.class);
        jdbcTemplate.update(
                """
                insert into org_position (source_snapshot_id, position_id, role_type)
                values (?, 'POS-AGENT-VACANT', 'AGENT')
                """,
                dailyRunId);
        jdbcTemplate.update(
                """
                insert into org_position_parent
                    (source_snapshot_id, position_id, role_type, parent_position_id, parent_role_type)
                values (?, 'POS-AGENT-VACANT', 'AGENT', 'POS-SUP-001', 'SUPERVISOR')
                """,
                dailyRunId);
        UUID coverOne = insertPositionDelegation("COVER001", "POS-AGENT-VACANT");
        UUID coverTwo = insertPositionDelegation("COVER002", "POS-AGENT-VACANT");
        UUID otherSeat = insertPositionDelegation("COVER003", "POS-AGENT-001");

        String response = mockMvc.perform(post("/api/v1/tms/sessions")
                        .header("X-Dev-Ccgid", "COVER001")
                        .header("X-Dev-Role", "AGENT")
                        .header("X-Rst-Delegation-Id", coverOne.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "toolkitId": "%s",
                                  "subtaskId": "%s",
                                  "processedVolume": 4,
                                  "reference": "INV-VACANT"
                                }
                                """.formatted(TOOLKIT_ID, SUBTASK_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agentCcgid").value(nullValue()))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sessionId = JsonPath.read(response, "$.id");
        String positionId = jdbcTemplate.queryForObject(
                "select position_id from tms_session where session_no = ?",
                String.class,
                sessionId);
        assertEquals("POS-AGENT-VACANT", positionId);

        mockMvc.perform(get("/api/v1/tms/sessions/{id}", sessionId)
                        .header("X-Dev-Ccgid", "COVER001")
                        .header("X-Dev-Role", "AGENT")
                        .header("X-Rst-Delegation-Id", coverOne.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(sessionId))
                .andExpect(jsonPath("$.agentCcgid").value(nullValue()));

        mockMvc.perform(get("/api/v1/tms/sessions/{id}", sessionId)
                        .header("X-Dev-Ccgid", "COVER002")
                        .header("X-Dev-Role", "AGENT")
                        .header("X-Rst-Delegation-Id", coverTwo.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(sessionId));

        mockMvc.perform(get("/api/v1/tms/sessions/{id}", sessionId)
                        .header("X-Dev-Ccgid", "COVER001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/tms-session-not-found"));

        mockMvc.perform(get("/api/v1/tms/sessions/{id}", sessionId)
                        .header("X-Dev-Ccgid", "AGENT001")
                        .header("X-Dev-Role", "AGENT"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/tms/sessions/{id}", sessionId)
                        .header("X-Dev-Ccgid", "COVER003")
                        .header("X-Dev-Role", "AGENT")
                        .header("X-Rst-Delegation-Id", otherSeat.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void agentSelectsToolkitFromMyHrAndSkpi() throws Exception {
        UUID toolkitId = UUID.fromString("10000000-0000-0000-0000-000000000091");
        UUID otherCenterToolkitId = UUID.fromString("10000000-0000-0000-0000-000000000092");
        UUID missingProcessToolkitId = UUID.fromString("10000000-0000-0000-0000-000000000093");
        UUID subtaskId = UUID.fromString("20000000-0000-0000-0000-000000000091");
        UUID myHrRunId = UUID.fromString("40000000-0000-0000-0000-000000000091");
        UUID skpiRunId = UUID.fromString("40000000-0000-0000-0000-000000000092");
        Instant now = Instant.parse("2026-08-05T01:00:00Z");
        jdbcTemplate.update(
                "delete from center_source where center in ('GBS PHILIPPINES', 'GBS LEBANON')");
        jdbcTemplate.update(
                """
                insert into center_source (center, source_mode, pending_org_ready, pending_kpi_ready) values
                    ('GBS PHILIPPINES', 'MYHR_SKPI', false, false),
                    ('GBS LEBANON', 'MYHR_SKPI', false, false)
                """);
        try {
            insertToolkit(toolkitId, "271594", "GBS PHILIPPINES", "PL3-IN", now);
            insertToolkit(otherCenterToolkitId, "271594", "GBS LEBANON", "PL3-IN", now);
            insertToolkit(missingProcessToolkitId, "271594", "GBS PHILIPPINES", "PL3-MISSING", now);
            jdbcTemplate.update(
                    """
                    insert into toolkit_subtask
                        (id, toolkit_id, name, display_order, enabled, is_deleted, version)
                    values (?, ?, 'Manual match', 1, true, false, 0)
                    """,
                    subtaskId,
                    toolkitId);
            jdbcTemplate.update(
                    """
                    insert into source_snapshot
                        (id, kind, center, sync_date, attempt_no, status, row_count, started_at, completed_at)
                    values (?, 'MYHR', '', current_date, 1, 'ACTIVE', 2, ?, ?)
                    """,
                    myHrRunId,
                    now,
                    now);
            jdbcTemplate.update(
                    """
                    insert into source_snapshot
                        (id, kind, center, sync_date, attempt_no, status, row_count, started_at, completed_at)
                    values (?, 'SHARED_KPI', '', current_date, 1, 'ACTIVE', 2, ?, ?)
                    """,
                    skpiRunId,
                    now,
                    now);
            insertMyHrPerson(myHrRunId, "S01029104", "GBS PHILIPPINES");
            insertMyHrPerson(myHrRunId, "S01304979", "GBS PHILIPPINES");
            insertMyHrPerson(myHrRunId, "S00000001", "GBS PHILIPPINES");
            insertMyHrSeat(myHrRunId, "S01029104", "271594", "SUPERVISOR", "GBS PHILIPPINES");
            insertMyHrSeat(myHrRunId, "S01304979", "178816", "AGENT", "GBS PHILIPPINES");
            insertMyHrSeat(myHrRunId, "S00000001", "178999", "AGENT", "GBS PHILIPPINES");
            insertMyHrEdge(myHrRunId, "178816", "AGENT", "271594", "SUPERVISOR");
            insertMyHrEdge(myHrRunId, "178999", "AGENT", "999999", "SUPERVISOR");
            insertProcess(skpiRunId, "GBS PHILIPPINES", "PL3-IN");
            insertProcess(skpiRunId, "GBS LEBANON", "PL3-IN");

            mockMvc.perform(get("/api/v1/toolkits")
                            .header("X-Dev-Ccgid", "S01304979")
                            .header("X-Dev-Role", "AGENT"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(toolkitId.toString()));

            mockMvc.perform(get("/api/v1/toolkits")
                            .header("X-Dev-Ccgid", "S00000001")
                            .header("X-Dev-Role", "AGENT"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(0));

            mockMvc.perform(post("/api/v1/tms/sessions")
                            .header("X-Dev-Ccgid", "S01304979")
                            .header("X-Dev-Role", "AGENT")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "toolkitId": "%s",
                                      "subtaskId": "%s",
                                      "processedVolume": 3,
                                      "reference": "MYHR-1"
                                    }
                                    """.formatted(toolkitId, subtaskId)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("running"));
        } finally {
            jdbcTemplate.update(
                    "delete from center_source where center in ('GBS PHILIPPINES', 'GBS LEBANON')");
        }
    }

    @Test
    void coveredVacantMyHrAgentSeatCanSelectToolkit() throws Exception {
        UUID toolkitId = UUID.fromString("10000000-0000-0000-0000-000000000094");
        UUID subtaskId = UUID.fromString("20000000-0000-0000-0000-000000000094");
        UUID myHrRunId = UUID.fromString("40000000-0000-0000-0000-000000000094");
        UUID skpiRunId = UUID.fromString("40000000-0000-0000-0000-000000000095");
        Instant now = Instant.parse("2026-08-05T01:00:00Z");
        jdbcTemplate.update("delete from center_source where center = 'GBS PHILIPPINES'");
        jdbcTemplate.update(
                """
                insert into center_source (center, source_mode, pending_org_ready, pending_kpi_ready)
                values ('GBS PHILIPPINES', 'MYHR_SKPI', false, false)
                """);
        try {
            insertToolkit(toolkitId, "271594", "GBS PHILIPPINES", "PL3-VACANT", now);
            jdbcTemplate.update(
                    """
                    insert into toolkit_subtask
                        (id, toolkit_id, name, display_order, enabled, is_deleted, version)
                    values (?, ?, 'Manual match', 1, true, false, 0)
                    """,
                    subtaskId,
                    toolkitId);
            jdbcTemplate.update(
                    """
                    insert into source_snapshot
                        (id, kind, center, sync_date, attempt_no, status, row_count, started_at, completed_at)
                    values (?, 'MYHR', '', current_date, 1, 'ACTIVE', 1, ?, ?)
                    """,
                    myHrRunId,
                    now,
                    now);
            jdbcTemplate.update(
                    """
                    insert into source_snapshot
                        (id, kind, center, sync_date, attempt_no, status, row_count, started_at, completed_at)
                    values (?, 'SHARED_KPI', '', current_date, 1, 'ACTIVE', 1, ?, ?)
                    """,
                    skpiRunId,
                    now,
                    now);
            insertMyHrPerson(myHrRunId, "S01029104", "GBS PHILIPPINES");
            insertMyHrSeat(myHrRunId, "S01029104", "271594", "SUPERVISOR", "GBS PHILIPPINES");
            jdbcTemplate.update(
                    """
                    insert into org_position (source_snapshot_id, position_id, role_type, center)
                    values (?, '178900', 'AGENT', 'GBS PHILIPPINES')
                    """,
                    myHrRunId);
            insertMyHrEdge(myHrRunId, "178900", "AGENT", "271594", "SUPERVISOR");
            insertProcess(skpiRunId, "GBS PHILIPPINES", "PL3-VACANT");
            UUID coverId = insertMyHrPositionDelegation("COVER-MYHR", "178900", "GBS PHILIPPINES");

            mockMvc.perform(get("/api/v1/toolkits")
                            .header("X-Dev-Ccgid", "COVER-MYHR")
                            .header("X-Dev-Role", "AGENT")
                            .header("X-Rst-Delegation-Id", coverId.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(toolkitId.toString()));

            mockMvc.perform(post("/api/v1/tms/sessions")
                            .header("X-Dev-Ccgid", "COVER-MYHR")
                            .header("X-Dev-Role", "AGENT")
                            .header("X-Rst-Delegation-Id", coverId.toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "toolkitId": "%s",
                                      "subtaskId": "%s",
                                      "processedVolume": 2,
                                      "reference": "MYHR-VACANT"
                                    }
                                    """.formatted(toolkitId, subtaskId)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("running"))
                    .andExpect(jsonPath("$.agentCcgid").value(nullValue()));
        } finally {
            jdbcTemplate.update("delete from center_source where center = 'GBS PHILIPPINES'");
        }
    }

    private void insertToolkit(
            UUID id, String supervisorPositionId, String center, String pl3Code, Instant createdAt) {
        jdbcTemplate.update(
                """
                insert into toolkit
                    (id, name, supervisor_position_id, center, domain, pl1, pl2,
                     pl3_name, primary_pl3_code, combine_subtasks_time, reference_required, enabled,
                     is_deleted, owner_ccgid, created_at, version)
                values (?, ?, ?, ?, 'Finance', 'Accounting', 'Record to Report',
                        ?, ?, false, false, true, false, 'S01029104', ?, 0)
                """,
                id,
                "Toolkit " + pl3Code + " " + center,
                supervisorPositionId,
                center,
                pl3Code,
                pl3Code,
                createdAt);
    }

    private void insertMyHrPerson(UUID runId, String ccgid, String center) {
        jdbcTemplate.update(
                """
                insert into org_person (source_snapshot_id, ccgid, emp_id, name, center)
                values (?, ?, ?, ?, ?)
                """,
                runId,
                ccgid,
                ccgid,
                ccgid,
                center);
    }

    private void insertMyHrSeat(UUID runId, String ccgid, String positionId, String roleType, String center) {
        jdbcTemplate.update(
                """
                insert into org_position (source_snapshot_id, position_id, role_type, center)
                values (?, ?, ?, ?)
                """,
                runId,
                positionId,
                roleType,
                center);
        jdbcTemplate.update(
                """
                insert into org_seat (source_snapshot_id, ccgid, position_id, role_type)
                values (?, ?, ?, ?)
                """,
                runId,
                ccgid,
                positionId,
                roleType);
    }

    private void insertMyHrEdge(
            UUID runId,
            String positionId,
            String roleType,
            String parentPositionId,
            String parentRoleType) {
        jdbcTemplate.update(
                """
                insert into org_position_parent
                    (source_snapshot_id, position_id, role_type, parent_position_id, parent_role_type)
                values (?, ?, ?, ?, ?)
                """,
                runId,
                positionId,
                roleType,
                parentPositionId,
                parentRoleType);
    }

    private void insertProcess(UUID runId, String center, String pl3Code) {
        jdbcTemplate.update(
                """
                insert into process_scope
                    (source_snapshot_id, center, pl3_code, pl3_name, domain, pl1, pl2)
                values (?, ?, ?, ?, 'Finance', 'Accounting', 'Record to Report')
                """,
                runId,
                center,
                pl3Code,
                pl3Code);
    }

    private UUID insertPositionDelegation(String delegateCcgid, String positionId) {
        return insertMyHrPositionDelegation(delegateCcgid, positionId, "GBS INDIA");
    }

    private UUID insertMyHrPositionDelegation(String delegateCcgid, String positionId, String center) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
                insert into rst_delegation
                    (id, delegator_ccgid, delegator_name, delegate_ccgid, delegate_name,
                     delegator_roles, delegator_center, status, subject_position_id,
                     assigned_by_ccgid, assigned_by_name, created_at)
                values (?, ?, ?, ?, ?, 'AGENT', ?, 'ACTIVE', ?, ?, ?, ?)
                """,
                id,
                positionId,
                positionId,
                delegateCcgid,
                delegateCcgid,
                center,
                positionId,
                "SUPERVISOR001",
                "Test Supervisor",
                Instant.parse("2026-08-05T01:00:00Z"));
        return id;
    }

    @Test
    void exportsMoreThan700TeamSessions() throws Exception {
        Instant now = Instant.parse("2026-08-05T03:00:00Z");
        String longRemarks = "R".repeat(400);
        for (int i = 0; i < 750; i++) {
            UUID sessionId = UUID.randomUUID();
            UUID eventId = UUID.randomUUID();
            jdbcTemplate.update(
                    """
                    insert into audit_event
                        (id, entity_type, entity_id, action, subject_ccgid, subject_name,
                         actor_ccgid, actor_name, subject_position_id, occurred_at)
                    values (?, 'TMS_SESSION', ?, 'CREATE', 'AGENT001', 'Test Agent',
                            'AGENT001', 'Test Agent', 'POS-AGENT-001', ?)
                    """,
                    eventId,
                    sessionId,
                    now);
            jdbcTemplate.update(
                    """
                    insert into tms_session
                        (id, session_no, agent_ccgid, position_id, latest_audit_event_id,
                         toolkit_id, toolkit_subtask_id, processed_volume, reference, remarks,
                         status, enabled, started_at, ended_at, net_duration_seconds,
                         created_at, updated_at, version)
                    values (?, ?, 'AGENT001', 'POS-AGENT-001', ?, ?, ?, 1, ?, ?,
                            'COMPLETED', true, ?, ?, 90, ?, ?, 0)
                    """,
                    sessionId,
                    "TMS-BULK-" + i,
                    eventId,
                    TOOLKIT_ID,
                    SUBTASK_ID,
                    "INV-" + i,
                    i == 0 ? longRemarks : "",
                    now,
                    now,
                    now,
                    now);
        }

        var result = mockMvc.perform(get("/api/v1/tms/team/sessions/export")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("status", "completed"))
                .andReturn();
        int status = result.getResponse().getStatus();
        byte[] body = result.getResponse().getContentAsByteArray();
        String contentType = result.getResponse().getContentType();
        if (status != 200) {
            throw new AssertionError("export status " + status + " type " + contentType
                    + " body " + result.getResponse().getContentAsString());
        }
        if (body.length < 1000 || contentType == null || !contentType.contains("spreadsheet")) {
            throw new AssertionError("unexpected export payload bytes=" + body.length + " type=" + contentType);
        }
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new java.io.ByteArrayInputStream(body))) {
            int lastRow = workbook.getSheetAt(0).getLastRowNum();
            if (lastRow != 750) {
                throw new AssertionError("expected 750 data rows, lastRow=" + lastRow);
            }
        }
    }

    @Test
    void rejectsAUserWithoutTheAgentRole() throws Exception {
        mockMvc.perform(get("/api/v1/toolkits")
                        .with(user("approver").roles("APPROVER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/access-denied"));
    }
}
