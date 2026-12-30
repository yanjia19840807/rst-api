package com.cmacgm.gbs.rst.api.supervisor.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.exercise.associateddata.application.ExerciseVolumeTrainingService;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.toolkit.application.ToolkitAssociatedDataService;
import com.cmacgm.gbs.rst.api.toolkit.application.ToolkitVolumeService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SupervisorApiIntegrationTests {

    private static final String SUPERVISOR_CCGID = "SUPERVISOR001";
    private static final UUID DAILY_RUN_ID =
            UUID.fromString("40000000-0000-0000-0000-000000000010");
    private static final UUID MONTHLY_RUN_ID =
            UUID.fromString("40000000-0000-0000-0000-000000000011");
    private static final String SUPERVISOR_POSITION_ID = "POS-SUP-001";
    private static final String PL3_CODE = "BANK_REC";
    private static final Instant NOW = Instant.parse("2026-08-05T01:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ToolkitAssociatedDataService toolkitAssociatedData;

    @Autowired
    private ToolkitVolumeService toolkitVolumes;

    @Autowired
    private ExerciseVolumeTrainingService volumeTraining;

    @Autowired
    private RstExerciseRepository exercises;

    @BeforeEach
    void seedSupervisorAndActiveTimesheet() {
        jdbcTemplate.update("delete from tms_pause_interval");
        jdbcTemplate.update("delete from tms_session");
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
        jdbcTemplate.update("delete from scenario_shift");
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
        jdbcTemplate.update("delete from toolkit_volume_slot");
        jdbcTemplate.update("delete from toolkit_holiday");
        jdbcTemplate.update("delete from toolkit_production_support_item");
        jdbcTemplate.update("delete from toolkit_team_setup");
        jdbcTemplate.update("delete from toolkit_volume_daily");
        jdbcTemplate.update("delete from toolkit_volume_monthly");
        jdbcTemplate.update("delete from exercise_shared_kpi_line");
        jdbcTemplate.update("delete from exercise_subtask");
        jdbcTemplate.update("delete from exercise_toolkit_snapshot");
        jdbcTemplate.update("delete from rst_exercise");
        jdbcTemplate.update("delete from toolkit_shared_kpi_selection");
        jdbcTemplate.update("delete from toolkit_subtask");
        jdbcTemplate.update("delete from toolkit");
        jdbcTemplate.update("delete from source_issue");
        jdbcTemplate.update("delete from supervisor_delivery_hc");
        jdbcTemplate.update("delete from supervisor_process");
        jdbcTemplate.update("delete from process_scope");
        jdbcTemplate.update("delete from org_seat");
        jdbcTemplate.update("delete from org_position_parent");
        jdbcTemplate.update("delete from org_position");
        jdbcTemplate.update("delete from org_person");
        jdbcTemplate.update("delete from source_snapshot");

        insertSyncRun(DAILY_RUN_ID, "DAILY", 3);
        insertSyncRun(MONTHLY_RUN_ID, "MONTHLY", 2);
        insertPerson(DAILY_RUN_ID, SUPERVISOR_CCGID, "Test Supervisor");
        insertPerson(DAILY_RUN_ID, "AGENT010", "Test Agent AGENT010");
        insertPerson(DAILY_RUN_ID, "AGENT011", "Test Agent AGENT011");
        insertPerson(DAILY_RUN_ID, "AGENT012", "Test Agent AGENT012");
        insertPosition(DAILY_RUN_ID, SUPERVISOR_POSITION_ID, "SUPERVISOR", "POS-SRM-001");
        insertPosition(DAILY_RUN_ID, "POS-SRM-001", "SR_MANAGER", null);
        insertPosition(DAILY_RUN_ID, "AGENT010", "AGENT", SUPERVISOR_POSITION_ID);
        insertPosition(DAILY_RUN_ID, "AGENT011", "AGENT", SUPERVISOR_POSITION_ID);
        insertPosition(DAILY_RUN_ID, "AGENT012", "AGENT", SUPERVISOR_POSITION_ID);
        insertSeat(DAILY_RUN_ID, SUPERVISOR_CCGID, SUPERVISOR_POSITION_ID, "SUPERVISOR");
        insertSeat(DAILY_RUN_ID, "AGENT010", "AGENT010", "AGENT");
        insertSeat(DAILY_RUN_ID, "AGENT011", "AGENT011", "AGENT");
        insertSeat(DAILY_RUN_ID, "AGENT012", "AGENT012", "AGENT");
        insertScope(MONTHLY_RUN_ID);
        insertKpi(MONTHLY_RUN_ID, "Carrier A", "GBS INDIA", "Australia", "2.000000");
        insertKpi(MONTHLY_RUN_ID, "Carrier B", "Singapore", "Germany", "3.000000");
    }

    @Test
    void exposesSupervisorToolkitHierarchyAndAggregatedSharedKpiCandidates() throws Exception {
        mockMvc.perform(get("/api/v1/timesheet/toolkit-hierarchy")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].supervisorPositionId").value(SUPERVISOR_POSITION_ID))
                .andExpect(jsonPath("$[0].pl3Code").value(PL3_CODE));

        mockMvc.perform(get("/api/v1/timesheet/shared-kpi-candidates")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("pl3Code", PL3_CODE)
                        .queryParam("supervisorPositionId", SUPERVISOR_POSITION_ID)
                        .queryParam("customerCountry", "Australia"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.syncDate").value("2026-08-05"))
                .andExpect(jsonPath("$.customerCountries[0]").value("Australia"))
                .andExpect(jsonPath("$.customerCountries[1]").value("Germany"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].carrier").value("Carrier A"))
                .andExpect(jsonPath("$.items[0].site").value("GBS INDIA"))
                .andExpect(jsonPath("$.items[0].customerCountry").value("Australia"))
                .andExpect(jsonPath("$.items[0].deliveryHc").value(2.0));
    }

    @Test
    void pagesFiltersAndSortsToolkitScopeAgents() throws Exception {
        mockMvc.perform(get("/api/v1/toolkits/scope-agents")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("center", "GBS INDIA")
                        .queryParam("supervisorPositionId", SUPERVISOR_POSITION_ID)
                        .queryParam("pl3Code", PL3_CODE)
                        .queryParam("page", "1")
                        .queryParam("pageSize", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processInScope").value(true))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.pageSize").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].ccgid").value("AGENT010"))
                .andExpect(jsonPath("$.items[1].ccgid").value("AGENT011"));

        mockMvc.perform(get("/api/v1/toolkits/scope-agents")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("center", "GBS INDIA")
                        .queryParam("supervisorPositionId", SUPERVISOR_POSITION_ID)
                        .queryParam("pl3Code", PL3_CODE)
                        .queryParam("query", "AGENT012")
                        .queryParam("sort", "ccgid")
                        .queryParam("direction", "desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].ccgid").value("AGENT012"));
    }

    @Test
    void keepsCommaInsideCustomerCountryOnSharedKpiCandidates() throws Exception {
        insertKpi(MONTHLY_RUN_ID, "CMA CGM", "CNCKG", "HONG KONG SAR, CHINA", "1.500000");

        mockMvc.perform(get("/api/v1/timesheet/shared-kpi-candidates")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("pl3Code", PL3_CODE)
                        .queryParam("supervisorPositionId", SUPERVISOR_POSITION_ID)
                        .queryParam("customerCountry", "HONG KONG SAR, CHINA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].carrier").value("CMA CGM"))
                .andExpect(jsonPath("$.items[0].site").value("CNCKG"))
                .andExpect(jsonPath("$.items[0].customerCountry").value("HONG KONG SAR, CHINA"))
                .andExpect(jsonPath("$.customerCountries", hasItem("HONG KONG SAR, CHINA")))
                .andExpect(jsonPath("$.customerCountries", not(hasItem("HONG KONG SAR"))))
                .andExpect(jsonPath("$.customerCountries", not(hasItem("CHINA"))));

        mockMvc.perform(get("/api/v1/timesheet/shared-kpi-candidates")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("pl3Code", PL3_CODE)
                        .queryParam("supervisorPositionId", SUPERVISOR_POSITION_ID)
                        .queryParam("customerCountry", "CHINA")
                        .queryParam("customerCountry", "HONG KONG SAR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void createsToolkitWithChildrenAndAllowsAnotherCountryOnTheSameHierarchy() throws Exception {
        String created = createToolkit("Bank Reconciliation Toolkit");
        String toolkitId = JsonPath.read(created, "$.id");

        mockMvc.perform(get("/api/v1/toolkits/{id}", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Bank Reconciliation Toolkit"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.subtasks.length()").value(1))
                .andExpect(jsonPath("$.subtasks[0].name").value("Manual match"))
                .andExpect(jsonPath("$.sharedKpiSelections.length()").value(1))
                .andExpect(jsonPath("$.sharedKpiSelections[0].carrier").value("Carrier A"));

        String second = mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Bank Reconciliation Germany", "Carrier B", "Singapore", "Germany")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sharedKpiSelections.length()").value(1))
                .andExpect(jsonPath("$.sharedKpiSelections[0].customerCountry").value("Germany"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String secondId = JsonPath.read(second, "$.id");

        org.junit.jupiter.api.Assertions.assertEquals(2, countActiveToolkits());
        org.junit.jupiter.api.Assertions.assertEquals(
                1, countActiveKpi(UUID.fromString(toolkitId), "Carrier A", "GBS INDIA", "Australia"));
        org.junit.jupiter.api.Assertions.assertEquals(
                1, countActiveKpi(UUID.fromString(secondId), "Carrier B", "Singapore", "Germany"));

        String duplicate = mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Duplicate Australia", "Carrier A", "GBS INDIA", "Australia")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sharedKpiSelections[0].customerCountry").value("Australia"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        org.junit.jupiter.api.Assertions.assertEquals(3, countActiveToolkits());
        org.junit.jupiter.api.Assertions.assertEquals(
                1, countActiveKpi(UUID.fromString(toolkitId), "Carrier A", "GBS INDIA", "Australia"));
        org.junit.jupiter.api.Assertions.assertEquals(
                1,
                countActiveKpi(
                        UUID.fromString(JsonPath.read(duplicate, "$.id")),
                        "Carrier A",
                        "GBS INDIA",
                        "Australia"));
    }

    @Test
    void sharedKpiMayOverlapAcrossToolkitsWhileSameToolkitStillRejectsDuplicates() throws Exception {
        String first = createToolkit("Australia and Germany");
        String firstId = JsonPath.read(first, "$.id");
        mockMvc.perform(put("/api/v1/toolkits/{id}", firstId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateKpis(
                                "Australia and Germany",
                                JsonPath.read(first, "$.version"),
                                kpiSelection("Carrier A", "GBS INDIA", "Australia"),
                                kpiSelection("Carrier B", "Singapore", "Germany"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharedKpiSelections.length()").value(2));

        String germanyOnly = mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Germany only", "Carrier B", "Singapore", "Germany")))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(2, countActiveToolkits());
        org.junit.jupiter.api.Assertions.assertEquals(
                2,
                jdbcTemplate.queryForObject(
                        """
                        select count(*) from toolkit_shared_kpi_selection
                        where toolkit_id = ? and is_deleted = false
                        """,
                        Integer.class,
                        UUID.fromString(firstId)));
        org.junit.jupiter.api.Assertions.assertEquals(
                1,
                countActiveKpi(
                        UUID.fromString(JsonPath.read(germanyOnly, "$.id")),
                        "Carrier B",
                        "Singapore",
                        "Germany"));
        org.junit.jupiter.api.Assertions.assertEquals(
                1, countActiveKpi(UUID.fromString(firstId), "Carrier B", "Singapore", "Germany"));

        insertKpi(MONTHLY_RUN_ID, "Carrier A", "Shanghai", "Australia", "1.000000");
        String otherSite = mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Australia Shanghai", "Carrier A", "Shanghai", "Australia")))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String otherSiteId = JsonPath.read(otherSite, "$.id");

        mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "lowercase country", "Carrier A", "GBS INDIA", "australia")))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/invalid-shared-kpi"));

        mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Duplicated lines",
                                  "description": "Integration test toolkit",
                                  "supervisorPositionId": "%s",
                                  "center": "GBS INDIA",
                                  "domain": "Finance",
                                  "pl1": "Accounting",
                                  "pl2": "Record to Report",
                                  "pl3Code": "%s",
                                  "pl3Name": "Bank Reconciliation",
                                  "combineSubtasksTime": false,
                                  "subtasks": [],
                                  "sharedKpiSelections": [
                                    %s,
                                    %s
                                  ]
                                }
                                """.formatted(
                                SUPERVISOR_POSITION_ID,
                                PL3_CODE,
                                kpiSelection("Carrier A", "Shanghai", "Australia"),
                                kpiSelection("Carrier A", "Shanghai", "Australia"))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/invalid-shared-kpi"));
        org.junit.jupiter.api.Assertions.assertEquals(3, countActiveToolkits());

        mockMvc.perform(post("/api/v1/toolkits/{id}/disable", firstId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
        String whileDisabled = mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Australia while disabled", "Carrier A", "GBS INDIA", "Australia")))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(
                1,
                countActiveKpi(
                        UUID.fromString(JsonPath.read(whileDisabled, "$.id")),
                        "Carrier A",
                        "GBS INDIA",
                        "Australia"));

        String held = mockMvc.perform(get("/api/v1/toolkits/{id}", otherSiteId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String overlapped = mockMvc.perform(put("/api/v1/toolkits/{id}", otherSiteId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateKpis(
                                "Australia Shanghai",
                                JsonPath.read(held, "$.version"),
                                kpiSelection("Carrier B", "Singapore", "Germany"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Australia Shanghai"))
                .andExpect(jsonPath("$.sharedKpiSelections[0].customerCountry").value("Germany"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(
                0, countActiveKpi(UUID.fromString(otherSiteId), "Carrier A", "Shanghai", "Australia"));
        org.junit.jupiter.api.Assertions.assertEquals(
                1, countActiveKpi(UUID.fromString(otherSiteId), "Carrier B", "Singapore", "Germany"));
        org.junit.jupiter.api.Assertions.assertEquals(
                1, countActiveKpi(UUID.fromString(firstId), "Carrier B", "Singapore", "Germany"));

        mockMvc.perform(put("/api/v1/toolkits/{id}", otherSiteId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateKpis(
                                "Australia and Germany",
                                JsonPath.read(overlapped, "$.version"),
                                kpiSelection("Carrier A", "Shanghai", "Australia"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/toolkit-name-exists"));
        mockMvc.perform(get("/api/v1/toolkits/{id}", otherSiteId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(jsonPath("$.name").value("Australia Shanghai"))
                .andExpect(jsonPath("$.sharedKpiSelections[0].customerCountry").value("Germany"));

        String released = mockMvc.perform(get("/api/v1/toolkits/{id}", firstId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        mockMvc.perform(put("/api/v1/toolkits/{id}", firstId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateKpis(
                                "Australia and Germany",
                                JsonPath.read(released, "$.version"),
                                kpiSelection("Carrier B", "Singapore", "Germany"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharedKpiSelections.length()").value(1))
                .andExpect(jsonPath("$.sharedKpiSelections[0].customerCountry").value("Germany"));
        org.junit.jupiter.api.Assertions.assertEquals(
                0, countActiveKpi(UUID.fromString(firstId), "Carrier A", "GBS INDIA", "Australia"));
        org.junit.jupiter.api.Assertions.assertEquals(
                2,
                jdbcTemplate.queryForObject(
                        """
                        select count(*) from toolkit_shared_kpi_selection
                        where toolkit_id = ? and is_deleted = true
                          and carrier = 'Carrier A' and customer_country = 'Australia'
                        """,
                        Integer.class,
                        UUID.fromString(firstId)));

        String reclaimed = mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Australia reclaimed", "Carrier A", "GBS INDIA", "Australia")))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(
                1,
                countActiveKpi(
                        UUID.fromString(JsonPath.read(reclaimed, "$.id")),
                        "Carrier A",
                        "GBS INDIA",
                        "Australia"));

        jdbcTemplate.update("update toolkit set is_deleted = true where id = ?", UUID.fromString(firstId));
        mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Germany after delete", "Carrier B", "Singapore", "Germany")))
                .andExpect(status().isCreated());

        insertHierarchy("OTHER_PL3", "Other Process");
        insertKpi(MONTHLY_RUN_ID, "OTHER_PL3", "Carrier A", "GBS INDIA", "Australia", "4.000000");
        mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Other PL3 Australia",
                                "OTHER_PL3",
                                "Other Process",
                                "Carrier A",
                                "GBS INDIA",
                                "Australia")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pl3Code").value("OTHER_PL3"));

        insertKpi(MONTHLY_RUN_ID, "Carrier C", "London", "France", "1.000000");
        UUID customerCareToolkit = UUID.fromString("10000000-0000-0000-0000-000000000077");
        insertToolkit(customerCareToolkit, SUPERVISOR_POSITION_ID, "Customer Care", "Customer Care France");
        insertSelection(customerCareToolkit, "Carrier C", "London", "France");
        mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Finance France", "Carrier C", "London", "France")))
                .andExpect(status().isCreated());

        insertKpi(MONTHLY_RUN_ID, "Carrier D", "Paris", "France", "1.000000");
        UUID otherSupervisorToolkit = UUID.fromString("10000000-0000-0000-0000-000000000088");
        insertToolkit(otherSupervisorToolkit, "POS-OTHER", "Finance", "Other supervisor France");
        insertSelection(otherSupervisorToolkit, "Carrier D", "Paris", "France");
        String ownFrance = mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(
                                "Own France", "Carrier D", "Paris", "France")))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        org.junit.jupiter.api.Assertions.assertEquals(
                1,
                countActiveKpi(
                        UUID.fromString(JsonPath.read(ownFrance, "$.id")),
                        "Carrier D",
                        "Paris",
                        "France"));
        org.junit.jupiter.api.Assertions.assertEquals(
                1, countActiveKpi(otherSupervisorToolkit, "Carrier D", "Paris", "France"));
    }

    @Test
    void filtersSupervisorToolkitListByNameAndPl3() throws Exception {
        createToolkit("Bank Reconciliation Toolkit");

        mockMvc.perform(get("/api/v1/toolkits/managed")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Bank Reconciliation Toolkit"))
                .andExpect(jsonPath("$.pl3Names[0]").value("Bank Reconciliation"))
                .andExpect(jsonPath("$.centers[0]").value("GBS INDIA"))
                .andExpect(jsonPath("$.domains[0]").value("Finance"))
                .andExpect(jsonPath("$.pl3s[0].code").value(PL3_CODE))
                .andExpect(jsonPath("$.pl3s[0].name").value("Bank Reconciliation"))
                .andExpect(jsonPath("$.carriers[0]").value("Carrier A"))
                .andExpect(jsonPath("$.sites[0]").value("GBS INDIA"))
                .andExpect(jsonPath("$.customerCountries[0]").value("Australia"));

        mockMvc.perform(get("/api/v1/toolkits/managed")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("name", "reconcil"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        mockMvc.perform(get("/api/v1/toolkits/managed")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("name", "invoice"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.pl3Names[0]").value("Bank Reconciliation"));

        mockMvc.perform(get("/api/v1/toolkits/managed")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("pl3Name", "Bank Reconciliation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        mockMvc.perform(get("/api/v1/toolkits/managed")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("pl3Name", "Invoice Processing"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(get("/api/v1/toolkits/managed")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("pl3Code", PL3_CODE)
                        .queryParam("center", "GBS INDIA")
                        .queryParam("domain", "Finance")
                        .queryParam("carrier", "Carrier A")
                        .queryParam("site", "GBS INDIA")
                        .queryParam("customerCountry", "Australia"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.carriers[0]").value("Carrier A"));

        mockMvc.perform(get("/api/v1/toolkits/managed")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("customerCountry", "China"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.customerCountries[0]").value("Australia"));
    }

    @Test
    void keepsNameTakenAfterToolkitDisable() throws Exception {
        String created = createToolkit("Reusable Toolkit");
        String toolkitId = JsonPath.read(created, "$.id");

        mockMvc.perform(post("/api/v1/toolkits/{id}/disable", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get("/api/v1/toolkits/managed")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].enabled").value(false));

        mockMvc.perform(get("/api/v1/toolkits/managed")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .queryParam("enabled", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest("Reusable Toolkit", true)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/toolkit-name-exists"));
    }

    @Test
    void disablesToolkitAndSyncsEveryReferencedSession() throws Exception {
        String created = createToolkit("History Toolkit");
        String toolkitId = JsonPath.read(created, "$.id");
        UUID toolkitUuid = UUID.fromString(toolkitId);
        insertTmsSession(
                UUID.fromString("61000000-0000-0000-0000-000000000001"),
                "TMS-HISTORY-COMPLETED",
                "AGENT010",
                toolkitUuid,
                "COMPLETED",
                Instant.parse("2026-08-10T10:00:00Z"));
        insertTmsSession(
                UUID.fromString("61000000-0000-0000-0000-000000000002"),
                "TMS-HISTORY-DISCARDED",
                "AGENT011",
                toolkitUuid,
                "DISCARDED",
                Instant.parse("2026-08-11T10:00:00Z"));
        createExercise(toolkitId);

        mockMvc.perform(post("/api/v1/toolkits/{id}/disable", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.syncedSessionCount").value(2));

        mockMvc.perform(post("/api/v1/toolkits/{id}/enable", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.syncedSessionCount").value(2));
    }

    @Test
    void disablesToolkitEvenWhenSessionsAreRunningOrPaused() throws Exception {
        String created = createToolkit("Busy Toolkit");
        String toolkitId = JsonPath.read(created, "$.id");
        UUID toolkitUuid = UUID.fromString(toolkitId);
        insertTmsSession(
                UUID.fromString("62000000-0000-0000-0000-000000000001"),
                "TMS-BUSY-RUNNING",
                "AGENT010",
                toolkitUuid,
                "RUNNING",
                Instant.parse("2026-08-12T10:00:00Z"));
        insertTmsSession(
                UUID.fromString("62000000-0000-0000-0000-000000000002"),
                "TMS-BUSY-PAUSED-1",
                "AGENT011",
                toolkitUuid,
                "PAUSED",
                Instant.parse("2026-08-12T11:00:00Z"));
        insertTmsSession(
                UUID.fromString("62000000-0000-0000-0000-000000000003"),
                "TMS-BUSY-PAUSED-2",
                "AGENT012",
                toolkitUuid,
                "PAUSED",
                Instant.parse("2026-08-12T12:00:00Z"));

        mockMvc.perform(post("/api/v1/toolkits/{id}/disable", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.syncedSessionCount").value(3));
    }

    @Test
    void disablesSubtaskAndSyncsReferencedSessions() throws Exception {
        String created = createToolkit("Busy Subtask Toolkit");
        String toolkitId = JsonPath.read(created, "$.id");
        String oldSubtaskId = JsonPath.read(created, "$.subtasks[0].id");
        insertTmsSession(
                UUID.fromString("63000000-0000-0000-0000-000000000001"),
                "TMS-TASK-RUNNING",
                "AGENT010",
                UUID.fromString(toolkitId),
                UUID.fromString(oldSubtaskId),
                "RUNNING",
                Instant.parse("2026-08-13T10:00:00Z"));
        insertTmsSession(
                UUID.fromString("63000000-0000-0000-0000-000000000002"),
                "TMS-TASK-PAUSED-1",
                "AGENT011",
                UUID.fromString(toolkitId),
                UUID.fromString(oldSubtaskId),
                "PAUSED",
                Instant.parse("2026-08-13T11:00:00Z"));
        insertTmsSession(
                UUID.fromString("63000000-0000-0000-0000-000000000003"),
                "TMS-TASK-PAUSED-2",
                "AGENT012",
                UUID.fromString(toolkitId),
                UUID.fromString(oldSubtaskId),
                "PAUSED",
                Instant.parse("2026-08-13T12:00:00Z"));

        mockMvc.perform(post("/api/v1/toolkits/{id}/subtasks/{subtaskId}/disable", toolkitId, oldSubtaskId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subtasks[0].enabled").value(false))
                .andExpect(jsonPath("$.syncedSessionCount").value(3));
    }

    @Test
    void addsSubtaskInlineWithoutRemovingExistingTasks() throws Exception {
        String created = createToolkit("Finished Subtask Toolkit");
        String toolkitId = JsonPath.read(created, "$.id");
        String oldSubtaskId = JsonPath.read(created, "$.subtasks[0].id");
        insertTmsSession(
                UUID.fromString("64000000-0000-0000-0000-000000000001"),
                "TMS-TASK-COMPLETED",
                "AGENT010",
                UUID.fromString(toolkitId),
                UUID.fromString(oldSubtaskId),
                "COMPLETED",
                Instant.parse("2026-08-14T10:00:00Z"));

        mockMvc.perform(post("/api/v1/toolkits/{id}/subtasks", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Replacement task",
                                  "description": "New active subtask",
                                  "displayOrder": 2
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtasks[0].id").value(oldSubtaskId))
                .andExpect(jsonPath("$.subtasks[0].enabled").value(true))
                .andExpect(jsonPath("$.subtasks[1].name").value("Replacement task"));
    }

    @Test
    void atomicallyUpdatesToolkitChildrenAndRejectsStaleVersion() throws Exception {
        String created = createToolkit("Original Toolkit");
        String toolkitId = JsonPath.read(created, "$.id");
        String oldSubtaskId = JsonPath.read(created, "$.subtasks[0].id");
        Number oldVersion = JsonPath.read(created, "$.version");

        String updateRequest = """
                {
                  "name": "Updated Toolkit",
                  "description": "Updated atomically",
                  "combineSubtasksTime": true,
                  "referenceRequired": true,
                  "version": %d,
                  "sharedKpiSelections": [
                    {
                      "carrier": "Carrier B",
                      "site": "Singapore",
                      "customerCountry": "Germany"
                    }
                  ]
                }
                """.formatted(oldVersion.longValue());

        mockMvc.perform(put("/api/v1/toolkits/{id}", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateRequest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Toolkit"))
                .andExpect(jsonPath("$.combineSubtasksTime").value(true))
                .andExpect(jsonPath("$.referenceRequired").value(true))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.version").value(greaterThan(oldVersion.intValue())))
                .andExpect(jsonPath("$.subtasks[0].id").value(oldSubtaskId))
                .andExpect(jsonPath("$.sharedKpiSelections.length()").value(1))
                .andExpect(jsonPath("$.sharedKpiSelections[0].carrier").value("Carrier B"))
                .andExpect(jsonPath("$.sharedKpiSelections[0].site").value("Singapore"))
                .andExpect(jsonPath("$.sharedKpiSelections[0].customerCountry").value("Germany"));

        Integer activeSubtasks = jdbcTemplate.queryForObject(
                "select count(*) from toolkit_subtask where toolkit_id = ? and is_deleted = false",
                Integer.class,
                UUID.fromString(toolkitId));
        Integer activeKpis = jdbcTemplate.queryForObject(
                """
                select count(*) from toolkit_shared_kpi_selection
                where toolkit_id = ? and is_deleted = false
                  and carrier = 'Carrier B' and site = 'Singapore'
                  and customer_country = 'Germany'
                """,
                Integer.class,
                UUID.fromString(toolkitId));
        org.junit.jupiter.api.Assertions.assertEquals(1, activeSubtasks);
        org.junit.jupiter.api.Assertions.assertEquals(1, activeKpis);

        mockMvc.perform(put("/api/v1/toolkits/{id}", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateRequest.replace("Updated Toolkit", "Stale overwrite")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/optimistic-lock-conflict"));

        mockMvc.perform(get("/api/v1/toolkits/{id}", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Toolkit"))
                .andExpect(jsonPath("$.subtasks.length()").value(1))
                .andExpect(jsonPath("$.subtasks[0].id").value(oldSubtaskId))
                .andExpect(jsonPath("$.subtasks[0].enabled").value(true));
    }

    @Test
    void freezesToolkitSubtasksAndHeadcountWhenExerciseIsCreated() throws Exception {
        String createdToolkit = createToolkit("Frozen Toolkit Name");
        String toolkitId = JsonPath.read(createdToolkit, "$.id");
        String exerciseRequest = exerciseRequest(toolkitId);

        String createdExercise = mockMvc.perform(post("/api/v1/exercises")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exerciseRequest))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.exercise.snapshot.toolkit.name").value("Frozen Toolkit Name"))
                .andExpect(jsonPath("$.exercise.snapshot.subtasks[0].name").value("Manual match"))
                .andExpect(jsonPath("$.exercise.snapshot.sharedKpis[0].deliveryHc").value(2.0))
                .andExpect(jsonPath("$.exercise.tmsFrom").isEmpty())
                .andExpect(jsonPath("$.exercise.tmsTo").isEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String exerciseId = JsonPath.read(createdExercise, "$.exercise.id");
        UUID createdExerciseId = UUID.fromString(exerciseId);

        org.junit.jupiter.api.Assertions.assertEquals(
                MONTHLY_RUN_ID,
                jdbcTemplate.queryForObject(
                        "select source_snapshot_id from exercise_toolkit_snapshot where exercise_id = ?",
                        UUID.class,
                        createdExerciseId));
        org.junit.jupiter.api.Assertions.assertEquals(
                MONTHLY_RUN_ID,
                jdbcTemplate.queryForObject(
                        """
                        select distinct source_snapshot_id
                        from exercise_shared_kpi_line
                        where exercise_id = ?
                        """,
                        UUID.class,
                        createdExerciseId));

        org.junit.jupiter.api.Assertions.assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "select count(*) from exercise_volume_monthly_input where exercise_id = ?",
                        Integer.class,
                        createdExerciseId));
        org.junit.jupiter.api.Assertions.assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "select count(*) from exercise_volume_daily_input where exercise_id = ?",
                        Integer.class,
                        createdExerciseId));
        org.junit.jupiter.api.Assertions.assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "select count(*) from exercise_volume_slot_input where exercise_id = ?",
                        Integer.class,
                        createdExerciseId));

        jdbcTemplate.update(
                "update toolkit set name = ?, version = version + 1 where id = ?",
                "Live Toolkit Renamed",
                UUID.fromString(toolkitId));
        jdbcTemplate.update(
                "update toolkit_subtask set name = ? where toolkit_id = ? and is_deleted = false",
                "Live Subtask Renamed",
                UUID.fromString(toolkitId));
        jdbcTemplate.update(
                """
                update supervisor_delivery_hc set hc = 99
                where source_snapshot_id = ? and carrier = 'Carrier A'
                  and site = 'GBS INDIA' and customer_country = 'Australia'
                """,
                MONTHLY_RUN_ID);

        mockMvc.perform(get("/api/v1/exercises/{id}", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.toolkit.name").value("Frozen Toolkit Name"))
                .andExpect(jsonPath("$.snapshot.subtasks[0].name").value("Manual match"))
                .andExpect(jsonPath("$.snapshot.sharedKpis[0].deliveryHc").value(2.0))
                .andExpect(jsonPath("$.snapshot.timesheetSyncDate").value("2026-08-05"));
    }

    @Test
    void refreshesFrozenToolkitSnapshotOnUnsubmittedExercise() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Refresh Source Toolkit"), "$.id");
        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        String scenarioId = JsonPath.read(
                mockMvc.perform(post("/api/v1/exercises/{id}/scenarios", exerciseId)
                                .header("X-Dev-Role", "SUPERVISOR")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "scenarioCode": "S1",
                                          "name": "Base",
                                          "rightSizingHc": 12
                                        }
                                        """))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                "$.id");
        UUID scenarioUuid = UUID.fromString(scenarioId);
        UUID monthlyForecastId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                insert into forecast_run
                    (id, scenario_id, run_no, forecast_level, method, method_version,
                     training_from, training_to, input_hash, status, started_at, completed_at)
                values (?, ?, 1, 'MONTHLY', 'SARIMAX', 'v1', ?, ?, ?, 'ACCEPTED', ?, ?)
                """,
                monthlyForecastId,
                scenarioUuid,
                LocalDate.parse("2024-10-01"),
                LocalDate.parse("2026-09-01"),
                "d".repeat(64),
                NOW,
                NOW);
        jdbcTemplate.update(
                """
                insert into simulation_run
                    (id, scenario_id, forecast_run_id, run_type, run_no, input_hash,
                     calculation_version, status, started_at, completed_at)
                values (?, ?, ?, 'MONTHLY_SIZING', 1, ?, 'v1', 'ACCEPTED', ?, ?),
                       (?, ?, ?, 'SLOT', 1, ?, 'v1', 'ACCEPTED', ?, ?)
                """,
                UUID.randomUUID(),
                scenarioUuid,
                monthlyForecastId,
                "e".repeat(64),
                NOW,
                NOW,
                UUID.randomUUID(),
                scenarioUuid,
                monthlyForecastId,
                "f".repeat(64),
                NOW,
                NOW);
        jdbcTemplate.update(
                "update rst_exercise set official_scenario_id = ? where id = ?",
                scenarioUuid,
                UUID.fromString(exerciseId));

        mockMvc.perform(get("/api/v1/exercises/{id}/toolkit-refresh", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(false))
                .andExpect(jsonPath("$.blocked").value(false));

        String toolkitAfterCreate = mockMvc.perform(get("/api/v1/toolkits/{id}", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        Number toolkitVersion = JsonPath.read(toolkitAfterCreate, "$.version");
        mockMvc.perform(put("/api/v1/toolkits/{id}", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Refreshed Toolkit Name",
                                  "description": "Updated after exercise create",
                                  "combineSubtasksTime": true,
                                  "version": %d,
                                  "sharedKpiSelections": [
                                    {
                                      "carrier": "Carrier A",
                                      "site": "GBS INDIA",
                                      "customerCountry": "Australia"
                                    }
                                  ]
                                }
                                """.formatted(toolkitVersion.longValue())))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/exercises/{id}", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.toolkit.name").value("Refresh Source Toolkit"))
                .andExpect(jsonPath("$.snapshot.toolkit.combineSubtasksTime").value(false));

        mockMvc.perform(get("/api/v1/exercises/{id}/toolkit-refresh", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.blocked").value(false));

        mockMvc.perform(post("/api/v1/exercises/{id}/toolkit-refresh", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exercise.snapshot.toolkit.name").value("Refreshed Toolkit Name"))
                .andExpect(jsonPath("$.exercise.snapshot.toolkit.combineSubtasksTime").value(true))
                .andExpect(jsonPath("$.exercise.officialScenarioId").isEmpty())
                .andExpect(jsonPath("$.notices", hasItem(containsString("Toolkit snapshot was refreshed"))))
                .andExpect(jsonPath("$.notices", hasItem(containsString("Slot simulation"))));

        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        "select count(*) from scenario where id = ? and is_deleted = false",
                        Integer.class,
                        scenarioUuid));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(0),
                jdbcTemplate.queryForObject(
                        "select count(*) from simulation_run where scenario_id = ?",
                        Integer.class,
                        scenarioUuid));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(0),
                jdbcTemplate.queryForObject(
                        "select count(*) from forecast_run where scenario_id = ?",
                        Integer.class,
                        scenarioUuid));
    }

    @Test
    void linksCompletedTmsSessionsInConfiguredPeriodOnCreate() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("TMS Population Toolkit"), "$.id");
        UUID toolkitUuid = UUID.fromString(toolkitId);
        String agentCcgid = "AGENT-TMS-001";
        UUID inRangeId = UUID.fromString("60000000-0000-0000-0000-000000000001");
        UUID outOfRangeId = UUID.fromString("60000000-0000-0000-0000-000000000002");
        UUID discardedId = UUID.fromString("60000000-0000-0000-0000-000000000003");

        insertCompletedTmsSession(
                inRangeId,
                "TMS-IN-RANGE",
                agentCcgid,
                toolkitUuid,
                Instant.parse("2026-08-15T10:00:00Z"));
        insertCompletedTmsSession(
                outOfRangeId,
                "TMS-OUT-RANGE",
                agentCcgid,
                toolkitUuid,
                Instant.parse("2026-07-15T10:00:00Z"));
        insertTmsSession(
                discardedId,
                "TMS-DISCARDED",
                agentCcgid,
                toolkitUuid,
                "DISCARDED",
                Instant.parse("2026-08-16T10:00:00Z"));

        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        mockMvc.perform(put("/api/v1/exercises/{id}/tms-period", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "tmsFrom": "2026-08-01",
                                  "tmsTo": "2026-08-31"
                                }
                                """))
                .andExpect(status().isOk());

        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        """
                        select count(*) from exercise_tms_session
                        where exercise_id = ? and tms_session_id = ?
                        """,
                        Integer.class,
                        UUID.fromString(exerciseId),
                        inRangeId));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(0),
                jdbcTemplate.queryForObject(
                        """
                        select count(*) from exercise_tms_session
                        where exercise_id = ? and tms_session_id in (?, ?)
                        """,
                        Integer.class,
                        UUID.fromString(exerciseId),
                        outOfRangeId,
                        discardedId));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        """
                        select count(*) from cycle_time_baseline
                        where exercise_id = ? and is_active = true and baseline_type = 'SYSTEM'
                        """,
                        Integer.class,
                        UUID.fromString(exerciseId)));
    }

    @Test
    void seedsToolkitLatestStateWithoutShiftOrManualCycleTime() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Archive Source Toolkit"), "$.id");
        String sourceId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        UUID sourceExerciseId = UUID.fromString(sourceId);
        seedArchivedAssociatedData(sourceExerciseId);

        String targetId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        UUID targetExerciseId = UUID.fromString(targetId);

        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        """
                        select count(*)
                        from exercise_production_support_item
                        where exercise_id = ? and is_deleted = false and activity = 'Archive reporting'
                        """,
                        Integer.class,
                        targetExerciseId));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(0),
                jdbcTemplate.queryForObject(
                        """
                        select count(*) from cycle_time_baseline
                        where exercise_id = ? and baseline_type = 'MANUAL'
                        """,
                        Integer.class,
                        targetExerciseId));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        """
                        select count(*)
                        from exercise_holiday
                        where exercise_id = ? and is_deleted = false and holiday_date = DATE '2024-12-25'
                        """,
                        Integer.class,
                        targetExerciseId));
    }

    @Test
    void rejectsCreateWhenSharedKpiNoLongerMatchesActiveTimesheet() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Stale KPI Toolkit"), "$.id");
        jdbcTemplate.update(
                """
                update toolkit_shared_kpi_selection
                   set is_deleted = true
                 where toolkit_id = ? and is_deleted = false
                """,
                UUID.fromString(toolkitId));
        jdbcTemplate.update(
                """
                insert into toolkit_shared_kpi_selection
                    (id, toolkit_id, carrier, site, customer_country, is_deleted, version)
                values (?, ?, 'Carrier Z', 'Nowhere', 'Mars', false, 0)
                """,
                UUID.randomUUID(),
                UUID.fromString(toolkitId));

        mockMvc.perform(post("/api/v1/exercises")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exerciseRequest(toolkitId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/stale-shared-kpi-selection"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString(
                        "Update the Toolkit Shared KPI")));

        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(0),
                jdbcTemplate.queryForObject(
                        "select count(*) from rst_exercise where toolkit_id = ?",
                        Integer.class,
                        UUID.fromString(toolkitId)));
    }

    @Test
    void appliesTmsPeriodAfterCreate() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("TMS Period Toolkit"), "$.id");
        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        mockMvc.perform(put("/api/v1/exercises/{id}/tms-period", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "tmsFrom": "2026-08-01",
                                  "tmsTo": "2026-08-31"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exercise.tmsFrom").value("2026-08-01"))
                .andExpect(jsonPath("$.exercise.tmsTo").value("2026-08-31"));
        mockMvc.perform(delete("/api/v1/exercises/{id}/tms-period", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exercise.tmsFrom").isEmpty())
                .andExpect(jsonPath("$.exercise.tmsTo").isEmpty());
    }

    @Test
    void changingSizingMonthClearsAllSavedResultsAndOfficial() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Sizing Month Reset Toolkit"), "$.id");
        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        String scenarioId = JsonPath.read(
                mockMvc.perform(post("/api/v1/exercises/{id}/scenarios", exerciseId)
                                .header("X-Dev-Role", "SUPERVISOR")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "scenarioCode": "S1",
                                          "name": "Base",
                                          "rightSizingHc": 12
                                        }
                                        """))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(),
                "$.id");
        UUID scenarioUuid = UUID.fromString(scenarioId);
        UUID monthlyForecastId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                insert into forecast_run
                    (id, scenario_id, run_no, forecast_level, method, method_version,
                     training_from, training_to, input_hash, status, started_at, completed_at)
                values (?, ?, 1, 'MONTHLY', 'SARIMAX', 'v1', ?, ?, ?, 'ACCEPTED', ?, ?)
                """,
                monthlyForecastId,
                scenarioUuid,
                LocalDate.parse("2024-10-01"),
                LocalDate.parse("2026-09-01"),
                "a".repeat(64),
                NOW,
                NOW);
        jdbcTemplate.update(
                """
                insert into simulation_run
                    (id, scenario_id, forecast_run_id, run_type, run_no, input_hash,
                     calculation_version, status, started_at, completed_at)
                values (?, ?, ?, 'MONTHLY_SIZING', 1, ?, 'v1', 'ACCEPTED', ?, ?),
                       (?, ?, ?, 'SLOT', 1, ?, 'v1', 'ACCEPTED', ?, ?)
                """,
                UUID.randomUUID(),
                scenarioUuid,
                monthlyForecastId,
                "b".repeat(64),
                NOW,
                NOW,
                UUID.randomUUID(),
                scenarioUuid,
                monthlyForecastId,
                "c".repeat(64),
                NOW,
                NOW);
        jdbcTemplate.update(
                "update rst_exercise set official_scenario_id = ? where id = ?",
                scenarioUuid,
                UUID.fromString(exerciseId));

        mockMvc.perform(put("/api/v1/exercises/{id}/periods", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sizingMonth": "2026-10"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exercise.sizingMonth").value("2026-10"))
                .andExpect(jsonPath("$.exercise.officialScenarioId").isEmpty())
                .andExpect(jsonPath("$.notices", hasItem(containsString(
                        "reset from the current Toolkit"))))
                .andExpect(jsonPath("$.notices", hasItem(containsString(
                        "Slot simulation"))))
                .andExpect(jsonPath("$.notices", hasItem(containsString(
                        "Official scenario was cleared"))));

        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        "select count(*) from scenario where id = ? and is_deleted = false",
                        Integer.class,
                        scenarioUuid));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(0),
                jdbcTemplate.queryForObject(
                        "select count(*) from simulation_run where scenario_id = ?",
                        Integer.class,
                        scenarioUuid));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(0),
                jdbcTemplate.queryForObject(
                        "select count(*) from forecast_run where scenario_id = ?",
                        Integer.class,
                        scenarioUuid));
    }

    @Test
    void rejectsSlotPeriodLongerThanTwelveWeeks() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Slot Limit Toolkit"), "$.id");
        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        mockMvc.perform(put("/api/v1/exercises/{id}/slot-period", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slotStartDate": "2026-09-07",
                                  "slotWeeks": 13
                                }
                                """))
                .andExpect(status().is(422));
    }

    @Test
    void appliesSlotPeriodAndGeneratesEmptyGrid() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Slot Period Toolkit"), "$.id");
        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        mockMvc.perform(put("/api/v1/exercises/{id}/slot-period", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slotStartDate": "2026-09-07",
                                  "slotWeeks": 1
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exercise.slotStartDate").value("2026-09-07"))
                .andExpect(jsonPath("$.exercise.slotWeeks").value(1))
                .andExpect(jsonPath("$.volumes.length()").value(336))
                .andExpect(jsonPath("$.volumes[0].actualVolume").isEmpty());
    }

    @Test
    void clearsSlotPeriodAndEmptiesGrid() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Clear Slot Period Toolkit"), "$.id");
        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        mockMvc.perform(put("/api/v1/exercises/{id}/slot-period", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slotStartDate": "2026-09-07",
                                  "slotWeeks": 1
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.volumes.length()").value(336));
        mockMvc.perform(delete("/api/v1/exercises/{id}/slot-period", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exercise.slotStartDate").isEmpty())
                .andExpect(jsonPath("$.exercise.slotWeeks").isEmpty())
                .andExpect(jsonPath("$.volumes.length()").value(0));
    }

    @Test
    void appliesSlotPeriodOverlaysToolkitVolume() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Slot Overlay Toolkit"), "$.id");
        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        LocalDateTime slotStart = LocalDateTime.of(2026, 9, 7, 9, 0);
        LocalDateTime slotEnd = LocalDateTime.of(2026, 9, 7, 9, 30);
        jdbcTemplate.update(
                """
                insert into toolkit_volume_slot
                    (id, toolkit_id, slot_start_at, slot_end_at, actual_volume, source_exercise_id)
                values (?, ?, ?, ?, 12.5, ?)
                """,
                UUID.randomUUID(),
                UUID.fromString(toolkitId),
                slotStart,
                slotEnd,
                UUID.fromString(exerciseId));
        mockMvc.perform(put("/api/v1/exercises/{id}/slot-period", exerciseId)
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slotStartDate": "2026-09-07",
                                  "slotWeeks": 1
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.volumes.length()").value(336));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        """
                        select count(*) from exercise_volume_slot_input
                        where exercise_id = ? and actual_volume = 12.5 and source_type = 'TOOLKIT'
                        """,
                        Integer.class,
                        UUID.fromString(exerciseId)));
    }

    @Test
    void writesToolkitSnapshotsAndUpsertsVolumeOnApproveWriter() throws Exception {
        String toolkitJson = createToolkit("Approve Snapshot Toolkit");
        String toolkitId = JsonPath.read(toolkitJson, "$.id");
        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        UUID toolkitUuid = UUID.fromString(toolkitId);
        UUID exerciseUuid = UUID.fromString(exerciseId);
        jdbcTemplate.update(
                """
                insert into exercise_holiday
                    (id, exercise_id, holiday_date, holiday_name, holiday_type, is_deleted, version)
                values (?, ?, DATE '2024-12-25', 'Christmas', 'HOLIDAY', false, 0)
                """,
                UUID.randomUUID(),
                exerciseUuid);
        jdbcTemplate.update(
                """
                insert into exercise_production_support_item
                    (id, exercise_id, lineage_id, category, activity, frequency_code,
                     volume, unit_of_measure, workload_per_unit_minutes, is_deleted, version)
                values (?, ?, ?, 'Operations', 'Approve reporting', 'MONTHLY',
                        10, 'case', 5, false, 0)
                """,
                UUID.randomUUID(),
                exerciseUuid,
                UUID.randomUUID());
        RstExercise exercise = exercises.findById(exerciseUuid).orElseThrow();
        toolkitAssociatedData.replaceSnapshots(exercise, SUPERVISOR_CCGID, NOW);
        toolkitVolumes.upsertMonthly(
                toolkitUuid,
                LocalDate.of(2026, 7, 1),
                new BigDecimal("100"),
                new BigDecimal("0.80"),
                exerciseUuid,
                SUPERVISOR_CCGID,
                NOW);
        toolkitVolumes.upsertMonthly(
                toolkitUuid,
                LocalDate.of(2026, 7, 1),
                new BigDecimal("110"),
                new BigDecimal("0.90"),
                exerciseUuid,
                SUPERVISOR_CCGID,
                NOW);
        toolkitVolumes.upsertDaily(
                toolkitUuid,
                LocalDate.of(2026, 7, 15),
                new BigDecimal("5"),
                new BigDecimal("1.10"),
                exerciseUuid,
                SUPERVISOR_CCGID,
                NOW);
        toolkitVolumes.upsertSlot(
                toolkitUuid,
                LocalDateTime.of(2026, 9, 7, 9, 0),
                LocalDateTime.of(2026, 9, 7, 9, 30),
                new BigDecimal("12.5"),
                exerciseUuid,
                SUPERVISOR_CCGID,
                NOW);

        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        "select count(*) from toolkit_team_setup where toolkit_id = ?",
                        Integer.class,
                        toolkitUuid));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        """
                        select count(*) from toolkit_holiday
                        where toolkit_id = ? and holiday_date = DATE '2024-12-25'
                        """,
                        Integer.class,
                        toolkitUuid));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        """
                        select count(*) from toolkit_production_support_item
                        where toolkit_id = ? and activity = 'Approve reporting'
                        """,
                        Integer.class,
                        toolkitUuid));
        org.junit.jupiter.api.Assertions.assertEquals(
                0,
                new BigDecimal("110.000000").compareTo(jdbcTemplate.queryForObject(
                        """
                        select actual_volume from toolkit_volume_monthly
                        where toolkit_id = ? and month = DATE '2026-07-01'
                        """,
                        BigDecimal.class,
                        toolkitUuid)));
        org.junit.jupiter.api.Assertions.assertEquals(
                0,
                new BigDecimal("0.90000000").compareTo(jdbcTemplate.queryForObject(
                        """
                        select commercial_ratio from toolkit_volume_monthly
                        where toolkit_id = ? and month = DATE '2026-07-01'
                        """,
                        BigDecimal.class,
                        toolkitUuid)));
        org.junit.jupiter.api.Assertions.assertEquals(
                0,
                new BigDecimal("1.10000000").compareTo(jdbcTemplate.queryForObject(
                        """
                        select daily_adjustment_ratio from toolkit_volume_daily
                        where toolkit_id = ? and volume_date = DATE '2026-07-15'
                        """,
                        BigDecimal.class,
                        toolkitUuid)));
        org.junit.jupiter.api.Assertions.assertEquals(
                Integer.valueOf(1),
                jdbcTemplate.queryForObject(
                        "select count(*) from toolkit_volume_slot where toolkit_id = ?",
                        Integer.class,
                        toolkitUuid));
    }

    @Test
    void seedsToolkitVolumeRatiosOnCreate() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Ratio Seed Toolkit"), "$.id");
        String sourceId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        jdbcTemplate.update(
                """
                insert into toolkit_volume_monthly
                    (id, toolkit_id, month, actual_volume, commercial_ratio, source_exercise_id)
                values (?, ?, DATE '2026-07-01', 100, 0.85, ?)
                """,
                UUID.randomUUID(),
                UUID.fromString(toolkitId),
                UUID.fromString(sourceId));
        jdbcTemplate.update(
                """
                insert into toolkit_volume_daily
                    (id, toolkit_id, volume_date, actual_volume, daily_adjustment_ratio,
                     source_exercise_id)
                values (?, ?, DATE '2026-07-15', 5, 1.10, ?)
                """,
                UUID.randomUUID(),
                UUID.fromString(toolkitId),
                UUID.fromString(sourceId));
        String targetId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        org.junit.jupiter.api.Assertions.assertEquals(
                0,
                new BigDecimal("0.85000000").compareTo(jdbcTemplate.queryForObject(
                        """
                        select commercial_ratio from exercise_volume_monthly_input
                        where exercise_id = ? and month = DATE '2026-07-01'
                        """,
                        BigDecimal.class,
                        UUID.fromString(targetId))));
        org.junit.jupiter.api.Assertions.assertEquals(
                0,
                new BigDecimal("1.10000000").compareTo(jdbcTemplate.queryForObject(
                        """
                        select daily_adjustment_ratio from exercise_volume_daily_input
                        where exercise_id = ? and volume_date = DATE '2026-07-15'
                        """,
                        BigDecimal.class,
                        UUID.fromString(targetId))));
    }

    @Test
    void exportsToolkitWorkbook() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Export Toolkit"), "$.id");
        var result = mockMvc.perform(get("/api/v1/toolkits/{id}/export", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andReturn();
        byte[] body = result.getResponse().getContentAsByteArray();
        org.junit.jupiter.api.Assertions.assertTrue(body.length > 100);
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new java.io.ByteArrayInputStream(body))) {
            org.junit.jupiter.api.Assertions.assertEquals(10, workbook.getNumberOfSheets());
            org.junit.jupiter.api.Assertions.assertEquals(
                    List.of(
                            "Toolkit",
                            "Subtasks",
                            "Shared KPI",
                            "Team Setup",
                            "Production Support",
                            "Calendar",
                            "TMS",
                            "Monthly Volume",
                            "Daily Volume",
                            "Slot Volume"),
                    java.util.stream.IntStream.range(0, workbook.getNumberOfSheets())
                            .mapToObj(i -> workbook.getSheetAt(i).getSheetName())
                            .toList());
        }
    }

    @Test
    void exportsSelectedToolkitWorkbookSections() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Partial Export Toolkit"), "$.id");
        var result = mockMvc.perform(get("/api/v1/toolkits/{id}/export", toolkitId)
                        .param("sections", "toolkit")
                        .param("sections", "monthlyVolume")
                        .param("sections", "tms")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andReturn();
        byte[] body = result.getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new java.io.ByteArrayInputStream(body))) {
            org.junit.jupiter.api.Assertions.assertEquals(
                    List.of("Toolkit", "TMS", "Monthly Volume"),
                    java.util.stream.IntStream.range(0, workbook.getNumberOfSheets())
                            .mapToObj(i -> workbook.getSheetAt(i).getSheetName())
                            .toList());
        }
    }

    @Test
    void alwaysIncludesToolkitInfoSheet() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Required Toolkit Sheet"), "$.id");
        var result = mockMvc.perform(get("/api/v1/toolkits/{id}/export", toolkitId)
                        .param("sections", "monthlyVolume")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andReturn();
        byte[] body = result.getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new java.io.ByteArrayInputStream(body))) {
            org.junit.jupiter.api.Assertions.assertEquals(
                    List.of("Toolkit", "Monthly Volume"),
                    java.util.stream.IntStream.range(0, workbook.getNumberOfSheets())
                            .mapToObj(i -> workbook.getSheetAt(i).getSheetName())
                            .toList());
        }
    }

    @Test
    void rejectsUnknownToolkitExportSection() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Invalid Export Toolkit"), "$.id");
        mockMvc.perform(get("/api/v1/toolkits/{id}/export", toolkitId)
                        .param("sections", "volume")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("Unknown export section")));
    }

    @Test
    void rejectsEmptyToolkitExportSections() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Empty Export Toolkit"), "$.id");
        mockMvc.perform(get("/api/v1/toolkits/{id}/export", toolkitId)
                        .param("sections", "")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("Select at least one export section")));
    }

    @Test
    void returnsToolkitLatestStateAndRelatedExercises() throws Exception {
        String toolkitId = JsonPath.read(createToolkit("Latest State Toolkit"), "$.id");

        mockMvc.perform(get("/api/v1/toolkits/{id}/latest-state", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.teamSetup").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.support.length()").value(0))
                .andExpect(jsonPath("$.holidays.length()").value(0))
                .andExpect(jsonPath("$.monthlyVolumes.length()").value(0))
                .andExpect(jsonPath("$.exercises.length()").value(0));

        String exerciseId = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        UUID toolkitUuid = UUID.fromString(toolkitId);
        UUID exerciseUuid = UUID.fromString(exerciseId);
        jdbcTemplate.update(
                """
                insert into exercise_holiday
                    (id, exercise_id, holiday_date, holiday_name, holiday_type, is_deleted, version)
                values (?, ?, DATE '2024-12-25', 'Christmas', 'HOLIDAY', false, 0)
                """,
                UUID.randomUUID(),
                exerciseUuid);
        jdbcTemplate.update(
                """
                insert into exercise_production_support_item
                    (id, exercise_id, lineage_id, category, activity, frequency_code,
                     volume, unit_of_measure, workload_per_unit_minutes, is_deleted, version)
                values (?, ?, ?, 'Operations', 'Latest reporting', 'MONTHLY',
                        10, 'case', 5, false, 0)
                """,
                UUID.randomUUID(),
                exerciseUuid,
                UUID.randomUUID());
        RstExercise exercise = exercises.findById(exerciseUuid).orElseThrow();
        toolkitAssociatedData.replaceSnapshots(exercise, SUPERVISOR_CCGID, NOW);
        toolkitVolumes.upsertMonthly(
                toolkitUuid,
                LocalDate.of(2026, 7, 1),
                new BigDecimal("110"),
                new BigDecimal("0.90"),
                exerciseUuid,
                SUPERVISOR_CCGID,
                NOW);

        mockMvc.perform(get("/api/v1/toolkits/{id}/latest-state", toolkitId)
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceExercise.id").value(exerciseId))
                .andExpect(jsonPath("$.teamSetup").isMap())
                .andExpect(jsonPath("$.support.length()").value(1))
                .andExpect(jsonPath("$.support[0].activity").value("Latest reporting"))
                .andExpect(jsonPath("$.holidays.length()").value(1))
                .andExpect(jsonPath("$.holidays[0].holidayName").value("Christmas"))
                .andExpect(jsonPath("$.monthlyVolumes.length()").value(1))
                .andExpect(jsonPath("$.monthlyVolumes[0].month").value("2026-07"))
                .andExpect(jsonPath("$.exercises.length()").value(1))
                .andExpect(jsonPath("$.exercises[0].id").value(exerciseId))
                .andExpect(jsonPath("$.exercises[0].workflowStatus").value("IN_PROGRESS"));
    }

    @Test
    void rejectsToolkitAndExerciseWithoutSharedKpiSelection() throws Exception {
        mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest("Missing KPI Toolkit", false)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/shared-kpi-selection-required"));

        UUID toolkitWithoutKpi = UUID.fromString("10000000-0000-0000-0000-000000000099");
        UUID subtaskId = UUID.fromString("20000000-0000-0000-0000-000000000099");
        jdbcTemplate.update(
                """
                insert into toolkit
                    (id, name, supervisor_position_id, center, domain, pl1, pl2,
                     pl3_name, primary_pl3_code, combine_subtasks_time, reference_required, enabled,
                     is_deleted, owner_ccgid, created_at, version)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, false, true, false, ?, ?, ?)
                """,
                toolkitWithoutKpi,
                "Legacy Toolkit Without KPI",
                SUPERVISOR_POSITION_ID,
                "GBS INDIA",
                "Finance",
                "Accounting",
                "Record to Report",
                "Bank Reconciliation",
                PL3_CODE,
                false,
                SUPERVISOR_CCGID,
                NOW,
                0);
        jdbcTemplate.update(
                """
                insert into toolkit_subtask
                    (id, toolkit_id, name, display_order, enabled, is_deleted, version)
                values (?, ?, ?, ?, true, false, ?)
                """,
                subtaskId,
                toolkitWithoutKpi,
                "Legacy subtask",
                1,
                0);

        mockMvc.perform(post("/api/v1/exercises")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exerciseRequest(toolkitWithoutKpi.toString())))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/shared-kpi-selection-required"));
    }

    @Test
    void recordsEachExerciseWriteOnceWithWhatChanged() throws Exception {
        String toolkit = createToolkit("Audited Toolkit");
        UUID toolkitId = UUID.fromString(JsonPath.read(toolkit, "$.id"));
        insertCompletedTmsSession(
                UUID.randomUUID(), "TMS-AUDIT-1", "AGENT010", toolkitId, Instant.parse("2026-08-04T02:00:00Z"));
        insertCompletedTmsSession(
                UUID.randomUUID(), "TMS-AUDIT-2", "AGENT010", toolkitId, Instant.parse("2026-08-04T03:00:00Z"));
        String id = JsonPath.read(createExercise(toolkitId.toString()), "$.exercise.id");
        String exercise = "/api/v1/exercises/" + id;
        audited(json(put(exercise + "/tms-period"), "{\"tmsFrom\":\"2026-08-01\",\"tmsTo\":\"2026-08-31\"}"));

        assertRecorded(json(put(exercise + "/team-setup"), """
                {"agentsLt6m":1,"agents6To24m":2,"agents24To48m":0,"agentsGt48m":0,"paidLeaveDays":10,
                 "otherLeaveDays":2,"availabilityRatio":0.8,"automationRatio":0,"maxOvertimeMinutes":0,
                 "weekendCode":"1"}
                """), "EXERCISE UPDATE", "Team Setup");
        String category = JsonPath.read(
                mockMvc.perform(json(as("ADMIN001", "ADMIN", post("/api/v1/admin/support-categories")),
                                "{\"name\":\"Audited category\"}"))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                "$.id");
        String support = """
                {"categoryId":"%s","activity":"%s","frequencyCode":"MONTHLY","volume":10,
                 "unitOfMeasure":"case","workloadPerUnitMinutes":5}
                """;
        assertRecorded(json(post(exercise + "/production-support"), support.formatted(category, "Reporting")),
                "EXERCISE UPDATE", "Reporting");
        String item = JsonPath.<List<String>>read(read(exercise + "/production-support"), "$..id").get(0);
        assertRecorded(json(put(exercise + "/production-support/" + item), support.formatted(category, "Checks")),
                "EXERCISE UPDATE", "Checks");
        assertRecorded(json(put(exercise + "/calendar"), """
                {"holidays":[{"holidayDate":"2026-09-10","holidayName":"Founders","holidayType":"HOLIDAY"}]}
                """), "EXERCISE UPDATE", "Calendar saved: 1 holiday.");
        assertRecorded(json(put(exercise + "/volumes/monthly"), """
                [{"month":"2026-07","actualVolume":110}]
                """), "EXERCISE UPDATE", "Monthly Volume saved: ");
        assertRecorded(json(put(exercise + "/volumes/daily"), """
                [{"volumeDate":"2026-07-01","actualVolume":11}]
                """), "EXERCISE UPDATE", "Daily Volume saved: ");
        audited(json(put(exercise + "/slot-period"), "{\"slotStartDate\":\"2026-09-07\",\"slotWeeks\":1}"));
        String slots = read(exercise + "/volumes/slot").replace("\"actualVolume\":null", "\"actualVolume\":4");
        assertRecorded(json(put(exercise + "/volumes/slot"), slots),
                "EXERCISE UPDATE", "Per-slot Volume saved: ");
        for (String part : List.of("production-support", "calendar", "volumes/monthly", "volumes/daily", "volumes/slot")) {
            byte[] file = mockMvc.perform(get(exercise + "/" + part + "/export").header("X-Dev-Role", "SUPERVISOR"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            assertRecorded(
                    multipart(exercise + "/" + part + "/import")
                            .file(new MockMultipartFile("file", "audited.xlsx", null, file)),
                    "EXERCISE UPDATE", "audited.xlsx");
        }

        assertRecorded(delete(exercise + "/production-support/" + item), "EXERCISE UPDATE", "Checks");
        assertRecorded(json(patch(exercise + "/cycle-time/sessions/TMS-AUDIT-1"), "{\"included\":false}"),
                "EXERCISE UPDATE", "TMS-AUDIT-1");
        String supportFile = mockMvc.perform(multipart(exercise + "/cycle-time/support-files")
                        .file(new MockMultipartFile(
                                "file", "evidence.pdf", "application/pdf", "evidence".getBytes()))
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String supportFileId = JsonPath.read(supportFile, "$.id");
        assertRecorded(json(post(exercise + "/cycle-time/manual"), """
                {"medianSeconds":90,"manualReason":"Measured on site","fileArtifactIds":["%s"]}
                """.formatted(supportFileId)), "EXERCISE UPDATE", "Measured on site");

        String scenarios = exercise + "/scenarios";
        assertRecorded(json(post(scenarios), """
                {"scenarioCode":"S1","name":"Base","rightSizingHc":12}
                """), "EXERCISE UPDATE", "Base");
        String scenario = JsonPath.<List<String>>read(read(scenarios), "$[*].id").get(0);
        assertRecorded(json(put(scenarios + "/" + scenario), "{\"name\":\"Peak\"}"), "EXERCISE UPDATE", "Peak");
        assertRecorded(json(put(scenarios + "/" + scenario + "/commit"), """
                {"name":"Peak","rightSizingHc":14,
                 "shifts":[{"shiftNo":1,"startTime":"09:00","durationMinutes":480,"headcount":14,"weekendCode":"1"}]}
                """), "EXERCISE UPDATE", "14");
        insertMonthlySizing(UUID.fromString(scenario), "14");
        assertRecorded(post(scenarios + "/" + scenario + "/official"), "EXERCISE UPDATE", "Official");

        insertPerson(DAILY_RUN_ID, "SRM001", "Sr Manager");
        insertSeat(DAILY_RUN_ID, "SRM001", "POS-SRM-001", "SR_MANAGER");
        insertPerson(DAILY_RUN_ID, "DH001", "Domain Head");
        insertPositionNode(DAILY_RUN_ID, "POS-DH-001", "DOMAIN_HEAD");
        insertSeat(DAILY_RUN_ID, "DH001", "POS-DH-001", "DOMAIN_HEAD");
        insertPerson(DAILY_RUN_ID, "LTH001", "Local Head");
        assertRecorded(json(as("ADMIN001", "ADMIN", put("/api/v1/center-roles")), """
                {"center":"GBS INDIA","mappings":[{"domain":"Finance","positionIds":["POS-DH-001"]}]}
                """), "CENTER_DOMAIN_HEAD CREATE", "Domain Head");
        String submit = "{\"remarks\":\"Please review\"}";
        assertRecorded(json(post(exercise + "/submit"), submit), "EXERCISE SUBMIT", null);
        UUID submission = jdbcTemplate.queryForObject(
                "select id from process_instance where exercise_id = ?", UUID.class, UUID.fromString(id));
        String approval = "/api/v1/approvals/" + submission;
        assertRecorded(json(as("SRM001", "SR_MANAGER", post(approval + "/return")), "{\"comments\":\"Fix HC\"}"),
                "EXERCISE RETURN", "Fix HC");
        assertRecorded(json(post(exercise + "/submit"), submit), "EXERCISE SUBMIT", null);
        assertRecorded(json(as("SRM001", "SR_MANAGER", post(approval + "/approve")), "{\"comments\":\"Good\"}"),
                "EXERCISE APPROVE", null);
        assertRecorded(as("DH001", "DOMAIN_HEAD", post(approval + "/approve")), "EXERCISE APPROVE", null);
        jdbcTemplate.update(
                "update forecast_run set input_hash = ? where scenario_id = ?",
                ToolkitVolumeService.hashPoints(
                        volumeTraining.assembleMonthly(exercises.findById(UUID.fromString(id)).orElseThrow())),
                UUID.fromString(scenario));
        assertThat(audited(as("LTH001", "LOCAL_TRANSFORMATION_HEAD", post(approval + "/approve"))))
                .extracting(row -> row.get("kind"), row -> row.get("object_name"))
                .containsExactlyInAnyOrder(
                        tuple("EXERCISE APPROVE", exerciseCode(id)),
                        tuple("TOOLKIT UPDATE", "Audited Toolkit"));
        jdbcTemplate.update("delete from scenario_shift");
        jdbcTemplate.update("delete from center_domain_head_assignee where center = 'GBS INDIA'");
        jdbcTemplate.update("delete from center_domain_head where center = 'GBS INDIA'");
        jdbcTemplate.update("delete from support_category where name = 'Audited category'");
    }

    @Test
    void recordsRemovedScenariosClearedResultsAndDeletedExercises() throws Exception {
        String toolkit = createToolkit("Removed Toolkit");
        String toolkitId = JsonPath.read(toolkit, "$.id");
        String subtask = JsonPath.<List<String>>read(toolkit, "$.subtasks[*].id").get(0);
        String subtasks = "/api/v1/toolkits/" + toolkitId + "/subtasks/" + subtask;
        Number version = JsonPath.read(toolkit, "$.version");
        assertRecorded(json(put(subtasks), """
                {"name":"Auto match","description":"Match bank transactions","version":%s}
                """.formatted(version)), "TOOLKIT_SUBTASK UPDATE", "Auto match");
        String id = JsonPath.read(createExercise(toolkitId), "$.exercise.id");
        String exercise = "/api/v1/exercises/" + id;
        audited(json(post(exercise + "/scenarios"), "{\"scenarioCode\":\"S1\",\"name\":\"Base\",\"rightSizingHc\":5}"));
        String scenario = JsonPath.<List<String>>read(read(exercise + "/scenarios"), "$[*].id").get(0);
        assertThat(audited(post(exercise + "/committed-results/clear"))).isEmpty();
        insertMonthlySizing(UUID.fromString(scenario), "5");
        assertRecorded(post(exercise + "/committed-results/clear"), "EXERCISE UPDATE", "leared");
        assertRecorded(delete(exercise + "/scenarios/" + scenario), "EXERCISE UPDATE", "Base");
        assertRecorded(delete(exercise), "EXERCISE DELETE", null);
    }

    private void assertRecorded(AbstractMockHttpServletRequestBuilder<?> request, String kind, String text)
            throws Exception {
        List<Map<String, Object>> rows = audited(request);
        assertThat(rows).extracting(row -> row.get("kind")).containsExactly(kind);
        assertThat(rows.get(0).get("object_name")).isNotNull();
        if (text == null) {
            assertThat(rows.get(0).get("detail")).isNull();
        } else {
            assertThat(String.valueOf(rows.get(0).get("detail"))).contains(text);
        }
    }

    /** Runs one write as the Supervisor unless a role is set, and returns the audit rows it added. */
    private List<Map<String, Object>> audited(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        jdbcTemplate.update("delete from audit_event");
        mockMvc.perform(request.with(built -> {
            if (built.getHeader("X-Dev-Role") == null) {
                built.addHeader("X-Dev-Role", "SUPERVISOR");
            }
            return built;
        })).andExpect(status().is2xxSuccessful());
        return jdbcTemplate.query(
                "select entity_type, action, object_name, detail from audit_event order by occurred_at",
                (row, index) -> {
                    Map<String, Object> values = new HashMap<>();
                    byte[] detail = row.getBytes("detail");
                    values.put("kind", row.getString("entity_type") + " " + row.getString("action"));
                    values.put("object_name", row.getString("object_name"));
                    values.put("detail", detail == null ? null : new String(detail, StandardCharsets.UTF_8));
                    return values;
                });
    }

    private String read(String path) throws Exception {
        return mockMvc.perform(get(path).header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String exerciseCode(String id) {
        return jdbcTemplate.queryForObject(
                "select exercise_code from rst_exercise where id = ?", String.class, UUID.fromString(id));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder as(
            String ccgid, String role, MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-Ccgid", ccgid).header("X-Dev-Role", role);
    }

    private void insertMonthlySizing(UUID scenarioId, String rightSizingHc) {
        UUID forecastId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                insert into forecast_run
                    (id, scenario_id, run_no, forecast_level, method, method_version,
                     training_from, training_to, input_hash, status, started_at, completed_at)
                values (?, ?, 1, 'MONTHLY', 'SARIMAX', 'v1', date '2024-10-01', date '2026-09-01', ?, 'ACCEPTED', ?, ?)
                """,
                forecastId, scenarioId, "d".repeat(64), NOW, NOW);
        jdbcTemplate.update(
                """
                insert into simulation_run
                    (id, scenario_id, forecast_run_id, run_type, run_no, input_hash,
                     calculation_version, status, started_at, completed_at)
                values (?, ?, ?, 'MONTHLY_SIZING', 1, ?, 'v1', 'ACCEPTED', ?, ?)
                """,
                runId, scenarioId, forecastId, "e".repeat(64), NOW, NOW);
        jdbcTemplate.update(
                """
                insert into monthly_sizing_result (id, simulation_run_id, month, right_sizing_hc)
                values (?, ?, date '2026-09-01', ?)
                """,
                UUID.randomUUID(), runId, new BigDecimal(rightSizingHc));
    }

    private String createToolkit(String name) throws Exception {
        return mockMvc.perform(post("/api/v1/toolkits")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createToolkitRequest(name, true)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private String createExercise(String toolkitId) throws Exception {
        return mockMvc.perform(post("/api/v1/exercises")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exerciseRequest(toolkitId)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private void seedArchivedAssociatedData(UUID exerciseId) {
        UUID supportItemId = UUID.randomUUID();
        UUID processId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        jdbcTemplate.update(
                "update rst_exercise set validated_at = ? where id = ?",
                NOW,
                exerciseId);
        jdbcTemplate.update(
                """
                insert into process_instance
                    (id, exercise_id, submitted_by_ccgid, submitted_at, status, current_step, version)
                values (?, ?, ?, ?, 'FINISHED', 3, 0)
                """,
                processId,
                exerciseId,
                SUPERVISOR_CCGID,
                NOW);
        jdbcTemplate.update(
                """
                insert into process_task
                    (id, instance_id, node_code, node_order, completion_strategy, status, created_at, completed_at)
                values (?, ?, 'LOCAL_TRANSFORMATION_HEAD', 3, 'OR', 'APPROVED', ?, ?)
                """,
                taskId,
                processId,
                NOW,
                NOW);
        jdbcTemplate.update(
                """
                insert into exercise_production_support_item
                    (id, exercise_id, lineage_id, category, activity, frequency_code,
                     volume, unit_of_measure, workload_per_unit_minutes, is_deleted, version)
                values (?, ?, ?, 'Operations', 'Archive reporting', 'MONTHLY',
                        10, 'case', 5, false, 0)
                """,
                supportItemId,
                exerciseId,
                supportItemId);
        jdbcTemplate.update(
                """
                insert into cycle_time_baseline
                    (id, exercise_id, baseline_type, median_seconds, sample_count,
                     calculation_method, manual_reason, is_active, calculated_at, calculated_by)
                values (?, ?, 'MANUAL', 120, null, 'MANUAL_ENTRY', 'Archive manual CT', true, ?, ?)
                """,
                UUID.randomUUID(),
                exerciseId,
                NOW,
                SUPERVISOR_CCGID);
        UUID toolkitId = jdbcTemplate.queryForObject(
                "select toolkit_id from rst_exercise where id = ?", UUID.class, exerciseId);
        jdbcTemplate.update(
                """
                insert into toolkit_team_setup
                    (toolkit_id, source_exercise_id, weekend_code, version)
                values (?, ?, '1', 0)
                """,
                toolkitId,
                exerciseId);
        jdbcTemplate.update(
                """
                insert into toolkit_production_support_item
                    (id, toolkit_id, source_exercise_id, lineage_id, category, activity,
                     frequency_code, volume, unit_of_measure, workload_per_unit_minutes)
                values (?, ?, ?, ?, 'Operations', 'Archive reporting', 'MONTHLY',
                        10, 'case', 5)
                """,
                UUID.randomUUID(),
                toolkitId,
                exerciseId,
                supportItemId);
        jdbcTemplate.update(
                """
                insert into toolkit_holiday
                    (id, toolkit_id, source_exercise_id, holiday_date, holiday_name, holiday_type)
                values (?, ?, ?, DATE '2024-12-25', 'Christmas', 'HOLIDAY')
                """,
                UUID.randomUUID(),
                toolkitId,
                exerciseId);
    }

    private String createToolkitRequest(String name, String carrier, String site, String country) {
        return createToolkitRequest(name, PL3_CODE, "Bank Reconciliation", carrier, site, country);
    }

    private String createToolkitRequest(
            String name, String pl3Code, String pl3Name, String carrier, String site, String country) {
        return """
                {
                  "name": "%s",
                  "description": "Integration test toolkit",
                  "supervisorPositionId": "%s",
                  "center": "GBS INDIA",
                  "domain": "Finance",
                  "pl1": "Accounting",
                  "pl2": "Record to Report",
                  "pl3Code": "%s",
                  "pl3Name": "%s",
                  "combineSubtasksTime": false,
                  "subtasks": [
                    {
                      "name": "Manual match",
                      "description": "Match bank transactions",
                      "displayOrder": 1
                    }
                  ],
                  "sharedKpiSelections": [
                    %s
                  ]
                }
                """.formatted(
                name,
                SUPERVISOR_POSITION_ID,
                pl3Code,
                pl3Name,
                kpiSelection(carrier, site, country));
    }

    private String updateKpis(String name, Object version, String... selections) {
        return """
                {
                  "name": "%s",
                  "description": "Integration test toolkit",
                  "combineSubtasksTime": false,
                  "version": %d,
                  "sharedKpiSelections": [%s]
                }
                """.formatted(name, ((Number) version).longValue(), String.join(",", selections));
    }

    private static String kpiSelection(String carrier, String site, String country) {
        return """
                {"carrier":"%s","site":"%s","customerCountry":"%s"}
                """.formatted(carrier, site, country);
    }

    private int countActiveToolkits() {
        return jdbcTemplate.queryForObject(
                "select count(*) from toolkit where is_deleted = false", Integer.class);
    }

    private int countActiveKpi(UUID toolkitId, String carrier, String site, String country) {
        return jdbcTemplate.queryForObject(
                """
                select count(*) from toolkit_shared_kpi_selection
                where toolkit_id = ? and is_deleted = false
                  and carrier = ? and site = ? and customer_country = ?
                """,
                Integer.class,
                toolkitId,
                carrier,
                site,
                country);
    }

    private void insertHierarchy(String pl3Code, String pl3Name) {
        jdbcTemplate.update(
                """
                insert into process_scope
                    (source_snapshot_id, center, pl3_code, pl3_name, domain, pl1, pl2)
                values (?, 'GBS INDIA', ?, ?, 'Finance', 'Accounting', 'Record to Report')
                """,
                MONTHLY_RUN_ID,
                pl3Code,
                pl3Name);
        jdbcTemplate.update(
                """
                insert into supervisor_process
                    (source_snapshot_id, supervisor_position_id, pl3_code, center)
                values (?, ?, ?, 'GBS INDIA')
                """,
                MONTHLY_RUN_ID,
                SUPERVISOR_POSITION_ID,
                pl3Code);
    }

    private void insertToolkit(UUID id, String supervisorPositionId, String domain, String name) {
        jdbcTemplate.update(
                """
                insert into toolkit
                    (id, name, supervisor_position_id, center, domain, pl1, pl2,
                     pl3_name, primary_pl3_code, combine_subtasks_time, reference_required, enabled,
                     is_deleted, owner_ccgid, created_at, version)
                values (?, ?, ?, 'GBS INDIA', ?, 'Accounting', 'Record to Report',
                        'Bank Reconciliation', ?, false, false, true, false, ?, ?, 0)
                """,
                id,
                name,
                supervisorPositionId,
                domain,
                PL3_CODE,
                SUPERVISOR_CCGID,
                NOW);
    }

    private void insertSelection(UUID toolkitId, String carrier, String site, String country) {
        jdbcTemplate.update(
                """
                insert into toolkit_shared_kpi_selection
                    (id, toolkit_id, carrier, site, customer_country, is_deleted, version)
                values (?, ?, ?, ?, ?, false, 0)
                """,
                UUID.randomUUID(),
                toolkitId,
                carrier,
                site,
                country);
    }

    private String createToolkitRequest(String name, boolean withKpi) {
        String sharedKpis = withKpi
                ? """
                  "sharedKpiSelections": [
                    {
                      "carrier": "Carrier A",
                      "site": "GBS INDIA",
                      "customerCountry": "Australia"
                    }
                  ]
                  """
                : "\"sharedKpiSelections\": []";
        return """
                {
                  "name": "%s",
                  "description": "Integration test toolkit",
                  "supervisorPositionId": "%s",
                  "center": "GBS INDIA",
                  "domain": "Finance",
                  "pl1": "Accounting",
                  "pl2": "Record to Report",
                  "pl3Code": "%s",
                  "pl3Name": "Bank Reconciliation",
                  "combineSubtasksTime": false,
                  "subtasks": [
                    {
                      "name": "Manual match",
                      "description": "Match bank transactions",
                      "displayOrder": 1
                    }
                  ],
                  %s
                }
                """.formatted(name, SUPERVISOR_POSITION_ID, PL3_CODE, sharedKpis);
    }

    private String exerciseRequest(String toolkitId) {
        return """
                {
                  "toolkitId": "%s",
                  "sizingMonth": "2026-09"
                }
                """.formatted(toolkitId);
    }

    private void insertCompletedTmsSession(
            UUID id, String sessionNo, String agentCcgid, UUID toolkitId, Instant startedAt) {
        insertTmsSession(id, sessionNo, agentCcgid, toolkitId, "COMPLETED", startedAt);
    }

    private void insertTmsSession(
            UUID id,
            String sessionNo,
            String agentCcgid,
            UUID toolkitId,
            String status,
            Instant startedAt) {
        insertTmsSession(id, sessionNo, agentCcgid, toolkitId, null, status, startedAt);
    }

    private void insertTmsSession(
            UUID id,
            String sessionNo,
            String agentCcgid,
            UUID toolkitId,
            UUID toolkitSubtaskId,
            String status,
            Instant startedAt) {
        boolean unfinished = "RUNNING".equals(status) || "PAUSED".equals(status);
        jdbcTemplate.update(
                """
                insert into tms_session
                    (id, session_no, agent_ccgid, toolkit_id, toolkit_subtask_id, processed_volume,
                     reference, remarks, status, enabled, started_at, ended_at,
                     net_duration_seconds,
                     created_at, updated_at, version)
                values (?, ?, ?, ?, ?, 10, 'REF', '', ?, true, ?, ?,
                        600,
                        ?, ?, 0)
                """,
                id,
                sessionNo,
                agentCcgid,
                toolkitId,
                toolkitSubtaskId,
                status,
                startedAt,
                unfinished ? null : startedAt.plusSeconds(600),
                NOW,
                NOW);
    }

    private void insertSyncRun(UUID id, String kind, int rowCount) {
        jdbcTemplate.update(
                """
                insert into source_snapshot
                    (id, kind, center, sync_date, attempt_no, status, row_count, started_at, completed_at)
                values (?, ?, 'GBS INDIA', date '2026-08-05', 1, 'ACTIVE', ?, ?, ?)
                """,
                id,
                kind,
                rowCount,
                NOW,
                NOW);
    }

    private void insertPerson(UUID runId, String ccgid, String name) {
        jdbcTemplate.update(
                "insert into org_person (source_snapshot_id, ccgid, emp_id, name, center) values (?, ?, ?, ?, ?)",
                runId,
                ccgid,
                ccgid,
                name,
                "GBS INDIA");
    }

    private void insertPosition(UUID runId, String positionId, String roleType, String parentPositionId) {
        insertPositionNode(runId, positionId, roleType);
        if (parentPositionId == null || parentPositionId.isBlank()) {
            return;
        }
        String parentRole = parentRoleOf(roleType, parentPositionId);
        insertPositionNode(runId, parentPositionId, parentRole);
        Long edges = jdbcTemplate.queryForObject(
                """
                select count(*) from org_position_parent
                where source_snapshot_id = ? and position_id = ? and role_type = ?
                  and parent_position_id = ? and parent_role_type = ?
                """,
                Long.class,
                runId,
                positionId,
                roleType,
                parentPositionId,
                parentRole);
        if (edges != null && edges > 0) {
            return;
        }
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
                parentRole);
    }

    private void insertPositionNode(UUID runId, String positionId, String roleType) {
        Long existing = jdbcTemplate.queryForObject(
                """
                select count(*) from org_position
                where source_snapshot_id = ? and position_id = ? and role_type = ?
                """,
                Long.class,
                runId,
                positionId,
                roleType);
        if (existing != null && existing > 0) {
            return;
        }
        jdbcTemplate.update(
                """
                insert into org_position (source_snapshot_id, position_id, role_type)
                values (?, ?, ?)
                """,
                runId,
                positionId,
                roleType);
    }

    private void insertSeat(UUID runId, String ccgid, String positionId, String roleType) {
        jdbcTemplate.update(
                """
                insert into org_seat
                    (source_snapshot_id, ccgid, position_id, role_type)
                values (?, ?, ?, ?)
                """,
                runId,
                ccgid,
                positionId,
                roleType);
    }

    private static String parentRoleOf(String roleType, String parentPositionId) {
        if (parentPositionId == null || parentPositionId.isBlank()) {
            return null;
        }
        return switch (roleType) {
            case "AGENT" -> "SUPERVISOR";
            case "SUPERVISOR" -> "SR_MANAGER";
            default -> null;
        };
    }

    private void insertScope(UUID runId) {
        jdbcTemplate.update(
                """
                insert into process_scope
                    (source_snapshot_id, center, pl3_code, pl3_name, domain, pl1, pl2)
                values (?, ?, ?, ?, ?, ?, ?)
                """,
                runId,
                "GBS INDIA",
                PL3_CODE,
                "Bank Reconciliation",
                "Finance",
                "Accounting",
                "Record to Report");
        jdbcTemplate.update(
                """
                insert into supervisor_process
                    (source_snapshot_id, supervisor_position_id, pl3_code, center)
                values (?, ?, ?, ?)
                """,
                runId,
                SUPERVISOR_POSITION_ID,
                PL3_CODE,
                "GBS INDIA");
    }

    private void insertKpi(UUID runId, String carrier, String site, String country, String hc) {
        insertKpi(runId, PL3_CODE, carrier, site, country, hc);
    }

    private void insertKpi(
            UUID runId, String pl3Code, String carrier, String site, String country, String hc) {
        jdbcTemplate.update(
                """
                insert into supervisor_delivery_hc
                    (source_snapshot_id, supervisor_position_id, pl3_code, center,
                     carrier, site, customer_country, hc)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                runId,
                SUPERVISOR_POSITION_ID,
                pl3Code,
                "GBS INDIA",
                carrier,
                site,
                country,
                new java.math.BigDecimal(hc));
    }
}
