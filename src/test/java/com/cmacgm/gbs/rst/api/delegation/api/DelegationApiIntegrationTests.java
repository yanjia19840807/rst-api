package com.cmacgm.gbs.rst.api.delegation.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.delegation.api.dto.DelegationCandidateView;
import com.cmacgm.gbs.rst.api.delegation.application.DelegationService;
import com.cmacgm.gbs.rst.api.security.RstAuthenticationToken;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.sso.SsoSessions;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DelegationApiIntegrationTests {

    private static final UUID DAILY_RUN_ID =
            UUID.fromString("40000000-0000-0000-0000-000000000210");
    private static final Instant NOW = Instant.parse("2026-08-05T01:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DelegationService delegations;

    @BeforeEach
    void seed() {
        jdbcTemplate.update("delete from audit_event where entity_type = 'DELEGATION'");
        jdbcTemplate.update("delete from rst_delegation");
        jdbcTemplate.update("delete from source_issue");
        jdbcTemplate.update("delete from supervisor_delivery_hc");
        jdbcTemplate.update("delete from supervisor_process");
        jdbcTemplate.update("delete from process_scope");
        jdbcTemplate.update("delete from org_seat");
        jdbcTemplate.update("delete from org_position_parent");
        jdbcTemplate.update("delete from org_position");
        jdbcTemplate.update("delete from org_person");
        jdbcTemplate.update("delete from source_snapshot");

        jdbcTemplate.update(
                """
                insert into source_snapshot
                    (id, kind, center, sync_date, attempt_no, status, row_count, started_at, completed_at)
                values (?, 'DAILY', 'GBS INDIA', date '2026-08-05', 1, 'ACTIVE', 2, ?, ?)
                """,
                DAILY_RUN_ID,
                NOW,
                NOW);
        insertPerson("SUPERVISOR001", "Test Supervisor", "GBS INDIA");
        insertPerson("SUPERVISOR002", "No Center Supervisor", "");
        insertPerson("SUPERVISOR003", "Peer Supervisor", "GBS INDIA");
        insertPerson("AGENT010", "Test Agent AGENT010", "GBS INDIA");
        insertPerson("AGENT011", "Test Agent AGENT011", "GBS INDIA");
        insertPerson("AGENT099", "Other Center Agent", "GBS LEBANON");
        insertPosition("POS-SUP-001", "SUPERVISOR");
        insertPosition("POS-SUP-002", "SUPERVISOR");
        insertPosition("POS-PEER-001", "SUPERVISOR");
        insertPosition("POS-AGT-010", "AGENT");
        insertPosition("POS-AGT-011", "AGENT");
        insertPosition("POS-AGT-099", "AGENT");
        insertSeat("SUPERVISOR001", "POS-SUP-001", "SUPERVISOR");
        insertSeat("SUPERVISOR002", "POS-SUP-002", "SUPERVISOR");
        insertSeat("SUPERVISOR003", "POS-PEER-001", "SUPERVISOR");
        insertSeat("AGENT010", "POS-AGT-010", "AGENT");
        insertSeat("AGENT011", "POS-AGT-011", "AGENT");
        insertSeat("AGENT099", "POS-AGT-099", "AGENT");
    }

    @Test
    void supervisorGrantsRevokesAndDelegateCanActAs() throws Exception {
        Instant from = Instant.now().minus(1, ChronoUnit.HOURS);
        Instant until = Instant.now().plus(7, ChronoUnit.DAYS);
        String created = mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-SUP-001","delegateCcgids":["SUPERVISOR003"],"validFrom":"%s","validUntil":"%s"}
                                """.formatted(from, until)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].delegatorCcgid").value("SUPERVISOR001"))
                .andExpect(jsonPath("$[0].delegateCcgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String id = JsonPath.read(created, "$[0].id");
        assertThat(jdbcTemplate.queryForObject(
                        """
                        select count(*) from audit_event
                        where entity_type = 'DELEGATION' and entity_id = ?::uuid and action = 'CREATE'
                        """,
                        Integer.class,
                        id))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                        """
                        select subject_position_id from audit_event
                        where entity_type = 'DELEGATION' and entity_id = ?::uuid and action = 'CREATE'
                        """,
                        String.class,
                        id))
                .isEqualTo("POS-SUP-001");

        mockMvc.perform(get("/api/v1/delegations/received")
                        .header("X-Dev-Ccgid", "SUPERVISOR003")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id));

        mockMvc.perform(get("/api/v1/me")
                        .header("X-Dev-Ccgid", "SUPERVISOR003")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .header("X-Rst-Delegation-Id", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("SUPERVISOR"))
                .andExpect(jsonPath("$.delegatedPositionId").value("POS-SUP-001"))
                .andExpect(jsonPath("$.actor.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.delegationId").value(id));

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR003")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .header("X-Rst-Delegation-Id", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-SUP-001","delegateCcgids":["SUPERVISOR001"],"validFrom":"%s","validUntil":"%s"}
                                """.formatted(from, until)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegation-write-forbidden"));

        mockMvc.perform(post("/api/v1/delegations/{id}/revoke", id)
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"));
        assertThat(jdbcTemplate.queryForObject(
                        """
                        select count(*) from audit_event
                        where entity_type = 'DELEGATION' and entity_id = ?::uuid and action = 'REVOKE'
                        """,
                        Integer.class,
                        id))
                .isEqualTo(1);

        mockMvc.perform(get("/api/v1/me")
                        .header("X-Dev-Ccgid", "SUPERVISOR003")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .header("X-Rst-Delegation-Id", id))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegation-inactive"));
    }

    @Test
    void hoWithoutEmployeeSeatCannotGrantAndCannotDelegateToSelf() throws Exception {
        Instant from = Instant.now().minus(1, ChronoUnit.HOURS);
        Instant until = Instant.now().plus(7, ChronoUnit.DAYS);

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "HO001")
                        .header("X-Dev-Role", "GOVERNANCE")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-SUP-001","delegateCcgids":["AGENT010"],"validFrom":"%s","validUntil":"%s"}
                                """.formatted(from, until)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-SUP-001","delegateCcgids":["SUPERVISOR001"],"validFrom":"%s","validUntil":"%s"}
                                """.formatted(from, until)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/cannot-delegate-self"));
    }

    @Test
    void agentCannotGrant() throws Exception {
        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "AGENT010")
                        .header("X-Dev-Role", "AGENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delegateCcgids":["AGENT011"]}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void delegateCannotGrantOnwardAndCannotPickSomeoneWhoAlreadyGranted() throws Exception {
        insertPosition("POS-SUP-003", "SUPERVISOR");
        insertSeat("SUPERVISOR003", "POS-SUP-003", "SUPERVISOR");
        Instant from = Instant.now().minus(1, ChronoUnit.HOURS);
        Instant until = Instant.now().plus(7, ChronoUnit.DAYS);
        String grantToPeer = """
                {"delegateCcgids":["SUPERVISOR003"],"validFrom":"%s","validUntil":"%s"}
                """.formatted(from, until);
        String peerGrantsOwnSeat = """
                {"delegateCcgids":["SUPERVISOR001"],"validFrom":"%s","validUntil":"%s"}
                """.formatted(from, until);

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(grantToPeer))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR003")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(peerGrantsOwnSeat))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegation-chain-forbidden"));

        jdbcTemplate.update("delete from rst_delegation");

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR003")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(peerGrantsOwnSeat))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(grantToPeer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegation-chain-forbidden"));
    }

    @Test
    void candidatesAndGrantStayInOwnCenter() throws Exception {
        Instant from = Instant.now().minus(1, ChronoUnit.HOURS);
        Instant until = Instant.now().plus(7, ChronoUnit.DAYS);

        mockMvc.perform(get("/api/v1/delegations/candidates")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .param("page", "1")
                        .param("pageSize", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.ccgid=='SUPERVISOR003')]").exists())
                .andExpect(jsonPath("$.items[?(@.ccgid=='AGENT010')]").exists())
                .andExpect(jsonPath("$.items[?(@.ccgid=='AGENT099')]").isEmpty());

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-SUP-001","delegateCcgids":["AGENT099"],"validFrom":"%s","validUntil":"%s"}
                                """.formatted(from, until)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegate-center-mismatch"));

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-SUP-001","delegateCcgids":["AGENT010"],"validFrom":"%s","validUntil":"%s"}
                                """.formatted(from, until)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].delegateCcgid").value("AGENT010"));
    }

    @Test
    void candidatesIncludeTheCaller() throws Exception {
        mockMvc.perform(get("/api/v1/delegations/candidates")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .param("q", "SUPERVISOR001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].ccgid").value("SUPERVISOR001"))
                .andExpect(jsonPath("$.items[0].name").value("Test Supervisor"));
    }

    @Test
    void candidatesUsePositionCenterWhenPersonAndPrincipalHaveNone() {
        RstPrincipal principal = new RstPrincipal(
                "SUPERVISOR002",
                "No Center Supervisor",
                "supervisor002@dev.local",
                Set.of("SUPERVISOR"),
                Set.of("SELF"),
                null);
        PageResponse<DelegationCandidateView> page = delegations.candidates(principal, "", null, 1, 20);
        assertThat(page.items())
                .extracting(DelegationCandidateView::ccgid)
                .contains("SUPERVISOR001", "SUPERVISOR003", "AGENT010")
                .doesNotContain("SUPERVISOR002", "AGENT099");
    }

    @Test
    void grantCoversEveryOccupiedPositionAndEveryRoleOnEach() throws Exception {
        insertPosition("POS-SUP-001", "AGENT");
        insertPosition("POS-SUP-003", "SUPERVISOR");
        insertSeat("SUPERVISOR001", "POS-SUP-003", "SUPERVISOR");

        String created = mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delegateCcgids":["SUPERVISOR003"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(JsonPath.<List<String>>read(created, "$[*].subjectPositionId"))
                .containsExactlyInAnyOrder("POS-SUP-001", "POS-SUP-003");
        assertThat(JsonPath.<List<String>>read(
                        created, "$[?(@.subjectPositionId=='POS-SUP-001')].delegatorRoles[*]"))
                .containsExactly("SUPERVISOR");
        assertThat(JsonPath.<List<String>>read(
                        created, "$[?(@.subjectPositionId=='POS-SUP-003')].delegatorRoles[*]"))
                .containsExactly("SUPERVISOR");
    }

    @Test
    void assignCoversEveryChildPositionHeldByTheSameOccupant() throws Exception {
        insertPosition("POS-AGT-012", "AGENT");
        insertSeat("AGENT010", "POS-AGT-012", "AGENT");
        insertParent("POS-AGT-010", "AGENT", "POS-SUP-001", "SUPERVISOR");
        insertParent("POS-AGT-012", "AGENT", "POS-SUP-001", "SUPERVISOR");
        insertParent("POS-AGT-011", "AGENT", "POS-SUP-001", "SUPERVISOR");

        String created = mockMvc.perform(post("/api/v1/delegations/assignments")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-AGT-010","delegateCcgids":["AGENT011"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(JsonPath.<List<String>>read(created, "$[*].subjectPositionId"))
                .containsExactlyInAnyOrder("POS-AGT-010", "POS-AGT-012");
    }

    @Test
    void blankDatesCreateOngoingAccess() throws Exception {
        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-SUP-001","delegateCcgids":["SUPERVISOR003"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].validFrom").value(nullValue()))
                .andExpect(jsonPath("$[0].validUntil").value(nullValue()));
    }

    @Test
    void assignmentScopeFollowsRole() throws Exception {
        insertPerson("SRM001", "Sr Manager", "GBS INDIA");
        insertPerson("DH001", "Domain Head", "GBS INDIA");
        insertPerson("AGENT012", "Dual Role", "GBS INDIA");
        insertPosition("POS-SRM-001", "SR_MANAGER");
        insertPosition("POS-DH-001", "DOMAIN_HEAD");
        insertPosition("POS-SUP-003", "SUPERVISOR");
        insertPosition("POS-AGT-012", "AGENT");
        insertSeat("SRM001", "POS-SRM-001", "SR_MANAGER");
        insertSeat("DH001", "POS-DH-001", "DOMAIN_HEAD");
        insertSeat("AGENT012", "POS-SUP-003", "SUPERVISOR");
        insertSeat("AGENT012", "POS-AGT-012", "AGENT");
        insertParent("POS-AGT-010", "AGENT", "POS-SUP-001", "SUPERVISOR");
        insertParent("POS-AGT-011", "AGENT", "POS-SUP-001", "SUPERVISOR");
        insertParent("POS-AGT-012", "AGENT", "POS-SUP-003", "SUPERVISOR");
        insertParent("POS-SUP-001", "SUPERVISOR", "POS-SRM-001", "SR_MANAGER");
        insertParent("POS-SUP-003", "SUPERVISOR", "POS-SRM-001", "SR_MANAGER");
        insertParent("POS-SRM-001", "SR_MANAGER", "POS-DH-001", "DOMAIN_HEAD");
        insertPosition("POS-VACANT-SUP", "SUPERVISOR");

        String supervisorPositions = mockMvc.perform(get("/api/v1/delegations/assignments")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(supervisorPositions, "$[*].positionId"))
                .containsExactlyInAnyOrder("POS-AGT-010", "POS-AGT-011");

        String supervisorPeople = mockMvc.perform(get("/api/v1/delegations/candidates")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .param("scope", "assignment")
                        .param("pageSize", "20"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(supervisorPeople, "$.items[*].ccgid"))
                .contains("SUPERVISOR001", "SUPERVISOR003", "SRM001", "DH001", "AGENT010", "AGENT011", "AGENT012")
                .doesNotContain("AGENT099");

        String managerPositions = mockMvc.perform(get("/api/v1/delegations/assignments")
                        .header("X-Dev-Ccgid", "SRM001")
                        .header("X-Dev-Role", "SR_MANAGER"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(managerPositions, "$[*].positionId"))
                .containsExactlyInAnyOrder(
                        "POS-SUP-001", "POS-SUP-003", "POS-AGT-010", "POS-AGT-011", "POS-AGT-012");

        String headPositions = mockMvc.perform(get("/api/v1/delegations/assignments")
                        .header("X-Dev-Ccgid", "DH001")
                        .header("X-Dev-Role", "DOMAIN_HEAD"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(headPositions, "$[*].positionId"))
                .contains(
                        "POS-SUP-001",
                        "POS-SUP-002",
                        "POS-SUP-003",
                        "POS-SRM-001",
                        "POS-DH-001",
                        "POS-AGT-010",
                        "POS-AGT-011",
                        "POS-AGT-012",
                        "POS-VACANT-SUP");

        String headPeople = mockMvc.perform(get("/api/v1/delegations/candidates")
                        .header("X-Dev-Ccgid", "DH001")
                        .header("X-Dev-Role", "DOMAIN_HEAD")
                        .param("scope", "assignment")
                        .param("pageSize", "20"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(headPeople, "$.items[*].ccgid"))
                .contains("SUPERVISOR001", "SRM001", "DH001", "AGENT012", "AGENT010", "AGENT011");

        String headGrantPeople = mockMvc.perform(get("/api/v1/delegations/candidates")
                        .header("X-Dev-Ccgid", "DH001")
                        .header("X-Dev-Role", "DOMAIN_HEAD")
                        .param("pageSize", "20"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(headGrantPeople, "$.items[*].ccgid"))
                .contains("AGENT010", "AGENT011")
                .doesNotContain("AGENT099");

        mockMvc.perform(post("/api/v1/delegations/assignments")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-AGT-012","delegateCcgids":["AGENT010"]}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegation-position-out-of-scope"));

        mockMvc.perform(post("/api/v1/delegations/assignments")
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-AGT-010","delegateCcgids":["SRM001"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].subjectPositionId").value("POS-AGT-010"))
                .andExpect(jsonPath("$[0].delegateCcgid").value("SRM001"));

        String created = mockMvc.perform(post("/api/v1/delegations/assignments")
                        .header("X-Dev-Ccgid", "DH001")
                        .header("X-Dev-Role", "DOMAIN_HEAD")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-SUP-003","delegateCcgids":["SUPERVISOR001"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(JsonPath.<List<String>>read(created, "$[*].subjectPositionId"))
                .containsExactlyInAnyOrder("POS-SUP-003", "POS-AGT-012");

        mockMvc.perform(post("/api/v1/delegations")
                        .header("X-Dev-Ccgid", "DH001")
                        .header("X-Dev-Role", "DOMAIN_HEAD")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delegateCcgids":["AGENT011"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].delegateCcgid").value("AGENT011"));

        mockMvc.perform(post("/api/v1/delegations/assignments")
                        .header("X-Dev-Ccgid", "DH001")
                        .header("X-Dev-Role", "DOMAIN_HEAD")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"positionId":"POS-AGT-011","delegateCcgids":["SUPERVISOR003"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].subjectPositionId").value("POS-AGT-011"))
                .andExpect(jsonPath("$[0].delegateCcgid").value("SUPERVISOR003"));
    }

    @Test
    void stopDelegationLeavesTheSignedInUserOnTheSameSession() throws Exception {
        UUID position = insertOpenDelegation("SUPERVISOR001", "SUPERVISOR003", "SUPERVISOR", "POS-SUP-001");
        UUID agentPosition = insertOpenDelegation("AGENT010", "SUPERVISOR003", "AGENT", "POS-AGT-010");
        UUID impersonation = insertOpenDelegation("SUPERVISOR001", "SUPERVISOR003", "SUPERVISOR", null);
        MockHttpSession session = loginSession(signedInSupervisor());

        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", position.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.delegationId").value(position.toString()))
                .andExpect(jsonPath("$.delegatedPositionId").value("POS-SUP-001"))
                .andExpect(jsonPath("$.roles[0]").value("SUPERVISOR"));
        assertThat(storedPrincipal(session).isDelegated()).isFalse();
        assertThat(storedPrincipal(session).ccgid()).isEqualTo("SUPERVISOR003");

        mockMvc.perform(post("/api/v1/delegations")
                        .session(session)
                        .header("X-Rst-Delegation-Id", position.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"delegateCcgids\":[\"AGENT010\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegation-write-forbidden"));
        assertThat(storedPrincipal(session).isDelegated()).isFalse();

        mockMvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.actor.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.delegationId").value(nullValue()))
                .andExpect(jsonPath("$.delegatedPositionId").value(nullValue()))
                .andExpect(jsonPath("$.roles[0]").value("SUPERVISOR"));

        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", "   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delegationId").value(nullValue()))
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"));

        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", agentPosition.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.delegationId").value(agentPosition.toString()))
                .andExpect(jsonPath("$.delegatedPositionId").value("POS-AGT-010"))
                .andExpect(jsonPath("$.roles[0]").value("AGENT"));
        assertThat(storedPrincipal(session).ccgid()).isEqualTo("SUPERVISOR003");
        assertThat(storedPrincipal(session).roles()).containsExactly("SUPERVISOR");

        mockMvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("SUPERVISOR"))
                .andExpect(jsonPath("$.delegatedPositionId").value(nullValue()))
                .andExpect(jsonPath("$.delegationId").value(nullValue()));

        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", impersonation.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR001"))
                .andExpect(jsonPath("$.actor.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.delegationId").value(impersonation.toString()))
                .andExpect(jsonPath("$.delegatedPositionId").value(nullValue()));
        assertThat(storedPrincipal(session).ccgid()).isEqualTo("SUPERVISOR003");
        assertThat(storedPrincipal(session).isDelegated()).isFalse();

        mockMvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.actor.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.delegationId").value(nullValue()));

        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", position.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delegatedPositionId").value("POS-SUP-001"))
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"));
        mockMvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.delegationId").value(nullValue()));
    }

    @Test
    void inactiveOrUnknownDelegationDoesNotStickToTheSession() throws Exception {
        UUID id = insertOpenDelegation("SUPERVISOR001", "SUPERVISOR003", "SUPERVISOR", "POS-SUP-001");
        MockHttpSession session = loginSession(signedInSupervisor());

        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", id.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delegationId").value(id.toString()));
        assertThat(storedPrincipal(session).isDelegated()).isFalse();

        mockMvc.perform(post("/api/v1/delegations/{id}/revoke", id)
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", id.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegation-inactive"));
        assertThat(storedPrincipal(session).isDelegated()).isFalse();
        assertThat(storedPrincipal(session).ccgid()).isEqualTo("SUPERVISOR003");

        mockMvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.delegationId").value(nullValue()));

        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", "not-a-uuid"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegation-inactive"));

        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type")
                        .value("https://rst.cmacgm.com/problems/delegation-inactive"));

        mockMvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.roles[0]").value("SUPERVISOR"))
                .andExpect(jsonPath("$.delegationId").value(nullValue()))
                .andExpect(jsonPath("$.delegatedPositionId").value(nullValue()));
    }

    @Test
    void poisonedDelegationSessionReturnsToTheSignedInUser() throws Exception {
        RstPrincipal signedIn = signedInSupervisor();
        RstPrincipal stuck = new RstPrincipal(
                "SUPERVISOR001",
                "Test Supervisor",
                "supervisor001@cma-cgm.com",
                Set.of("AGENT"),
                Set.of(),
                "GBS INDIA",
                "SUPERVISOR003",
                "Peer Supervisor",
                UUID.randomUUID(),
                "POS-AGT-010");
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new RstAuthenticationToken(
                stuck,
                "sso",
                List.of(new SimpleGrantedAuthority("ROLE_AGENT"))));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        session.setAttribute(SsoSessions.PRINCIPAL, signedIn);

        mockMvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.roles[0]").value("SUPERVISOR"))
                .andExpect(jsonPath("$.delegationId").value(nullValue()))
                .andExpect(jsonPath("$.delegatedPositionId").value(nullValue()));
        assertThat(storedPrincipal(session).isDelegated()).isFalse();
        assertThat(storedPrincipal(session).ccgid()).isEqualTo("SUPERVISOR003");

        UUID id = insertOpenDelegation("AGENT010", "SUPERVISOR003", "AGENT", "POS-AGT-010");
        mockMvc.perform(get("/api/v1/me")
                        .session(session)
                        .header("X-Rst-Delegation-Id", id.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.delegatedPositionId").value("POS-AGT-010"))
                .andExpect(jsonPath("$.roles[0]").value("AGENT"));
        assertThat(storedPrincipal(session).isDelegated()).isFalse();
        assertThat(storedPrincipal(session).roles()).containsExactly("SUPERVISOR");

        mockMvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ccgid").value("SUPERVISOR003"))
                .andExpect(jsonPath("$.roles[0]").value("SUPERVISOR"))
                .andExpect(jsonPath("$.delegationId").value(nullValue()));
    }

    @Test
    void supervisorCanRevokeCoverageOnAPositionInScope() throws Exception {
        insertParent("POS-AGT-010", "AGENT", "POS-SUP-001", "SUPERVISOR");
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
                insert into rst_delegation (
                    id, delegator_ccgid, delegator_name, delegate_ccgid, delegate_name,
                    delegator_roles, delegator_center, status, subject_position_id,
                    assigned_by_ccgid, assigned_by_name, created_at)
                values (?, 'AGENT010', 'Test Agent AGENT010', 'AGENT011', 'Test Agent AGENT011',
                    'AGENT', 'GBS INDIA', 'ACTIVE', 'POS-AGT-010', 'AGENT010', 'Test Agent AGENT010', ?)
                """,
                id,
                Instant.now());

        mockMvc.perform(post("/api/v1/delegations/{id}/revoke", id)
                        .header("X-Dev-Ccgid", "SUPERVISOR002")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/delegations/{id}/revoke", id)
                        .header("X-Dev-Ccgid", "SUPERVISOR001")
                        .header("X-Dev-Role", "SUPERVISOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"));
    }

    private UUID insertOpenDelegation(
            String delegatorCcgid, String delegateCcgid, String roles, String positionId) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
                insert into rst_delegation (
                    id, delegator_ccgid, delegator_name, delegate_ccgid, delegate_name,
                    delegator_roles, delegator_center, status, subject_position_id,
                    assigned_by_ccgid, assigned_by_name, created_at)
                values (?, ?, ?, ?, ?, ?, 'GBS INDIA', 'ACTIVE', ?, ?, ?, ?)
                """,
                id,
                delegatorCcgid,
                delegatorCcgid,
                delegateCcgid,
                delegateCcgid,
                roles,
                positionId,
                delegatorCcgid,
                delegatorCcgid,
                Instant.now());
        return id;
    }

    private static RstPrincipal signedInSupervisor() {
        return new RstPrincipal(
                "SUPERVISOR003",
                "Peer Supervisor",
                "supervisor003@cma-cgm.com",
                Set.of("SUPERVISOR"),
                Set.of("TIMESHEET", "SELF"),
                "GBS INDIA");
    }

    private static MockHttpSession loginSession(RstPrincipal signedIn) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new RstAuthenticationToken(
                signedIn,
                "sso",
                signedIn.roles().stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList()));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        session.setAttribute(SsoSessions.PRINCIPAL, signedIn);
        return session;
    }

    private static RstPrincipal storedPrincipal(MockHttpSession session) {
        SecurityContext context = (SecurityContext) session.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        return ((RstAuthenticationToken) context.getAuthentication()).getPrincipal();
    }

    private void insertPerson(String ccgid, String name, String center) {
        jdbcTemplate.update(
                """
                insert into org_person
                    (source_snapshot_id, ccgid, emp_id, name, center)
                values (?, ?, ?, ?, ?)
                """,
                DAILY_RUN_ID,
                ccgid,
                ccgid,
                name,
                center);
    }

    private void insertPosition(String positionId, String roleType) {
        jdbcTemplate.update(
                """
                insert into org_position
                    (source_snapshot_id, position_id, role_type)
                values (?, ?, ?)
                """,
                DAILY_RUN_ID,
                positionId,
                roleType);
    }

    private void insertParent(
            String positionId, String roleType, String parentPositionId, String parentRoleType) {
        jdbcTemplate.update(
                """
                insert into org_position_parent
                    (source_snapshot_id, position_id, role_type, parent_position_id, parent_role_type)
                values (?, ?, ?, ?, ?)
                """,
                DAILY_RUN_ID,
                positionId,
                roleType,
                parentPositionId,
                parentRoleType);
    }

    private void insertSeat(String ccgid, String positionId, String roleType) {
        jdbcTemplate.update(
                """
                insert into org_seat
                    (source_snapshot_id, ccgid, position_id, role_type)
                values (?, ?, ?, ?)
                """,
                DAILY_RUN_ID,
                ccgid,
                positionId,
                roleType);
    }
}
