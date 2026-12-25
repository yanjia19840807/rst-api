package com.cmacgm.gbs.rst.api.domainhead.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEvent;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.domainhead.api.dto.DomainHeadAssigneeView;
import com.cmacgm.gbs.rst.api.domainhead.api.dto.DomainHeadPageView;
import com.cmacgm.gbs.rst.api.domainhead.api.dto.SaveDomainHeadsRequest;
import com.cmacgm.gbs.rst.api.domainhead.domain.CenterDomainHead;
import com.cmacgm.gbs.rst.api.domainhead.domain.CenterDomainHeadAssignee;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadAssigneeRepository;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadRepository;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterLthRepository;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.Occupant;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPersonRepository;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import com.cmacgm.gbs.rst.api.workflow.application.WorkflowRouter;
import com.cmacgm.gbs.rst.api.workflow.persistence.ProcessInstanceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Monthly writes CUSTOMER CARE and SKPI writes Customer Care. A Center that switches
 * source keeps the Domain Heads it configured under the other spelling.
 */
class DomainHeadConfigDomainSpellingTests {

    private static final String INDIA = "GBS INDIA";
    private static final RstPrincipal ADMIN =
            new RstPrincipal("ADMIN-1", "Admin", "admin@cma-cgm.com", Set.of(RstRoles.ADMIN), Set.of(), INDIA);

    private final CenterDomainHeadRepository mappings = mock(CenterDomainHeadRepository.class);
    private final CenterDomainHeadAssigneeRepository assignees = mock(CenterDomainHeadAssigneeRepository.class);
    private final WorkforceRead workforce = mock(WorkforceRead.class);
    private final CenterSourceService centerSources = mock(CenterSourceService.class);
    private final OrgPersonRepository people = mock(OrgPersonRepository.class);
    private final AuditRecorder audits = mock(AuditRecorder.class);

    private final List<CenterDomainHead> mappingRows = new ArrayList<>();
    private final List<CenterDomainHeadAssignee> rows = new ArrayList<>();

    private DomainHeadConfigService service;

    @BeforeEach
    void setUp() {
        service = new DomainHeadConfigService(
                mappings, assignees, mock(CenterLthRepository.class), mock(TimesheetReadService.class),
                workforce, centerSources, people, mock(ProcessInstanceRepository.class), audits,
                mock(DomainHeadSeatSync.class));
        AuditEvent event = mock(AuditEvent.class);
        when(event.getId()).thenReturn(UUID.randomUUID());
        when(audits.recordCurrent(any(), any(), any())).thenReturn(event);
        when(centerSources.sourceMode(INDIA)).thenReturn(CenterSource.MYHR_SKPI);
        when(people.countActiveMyHrInCenter(INDIA)).thenReturn(10L);
        when(workforce.domainsInCenter(INDIA)).thenReturn(List.of("Customer Care", "Finance"));
        when(workforce.positionInCenter(eq(INDIA), anyString())).thenReturn(true);
        when(workforce.personInCenter(anyString(), eq(INDIA))).thenReturn(true);
        when(workforce.occupantInCenter(eq(INDIA), anyString())).thenAnswer(call -> {
            String position = call.getArgument(1);
            return new Occupant(position, "S-" + position, "Name " + position);
        });
        when(mappings.findByKeyCenter(INDIA)).thenAnswer(call -> List.copyOf(mappingRows));
        when(mappings.saveAndFlush(any())).thenAnswer(call -> {
            mappingRows.add(call.getArgument(0));
            return call.getArgument(0);
        });
        when(assignees.findByKeyCenterOrderBySortOrderAsc(INDIA)).thenAnswer(call -> rows.stream()
                .sorted(Comparator.comparingInt(CenterDomainHeadAssignee::getSortOrder))
                .toList());
        org.mockito.Mockito.doAnswer(call -> {
            Iterable<CenterDomainHeadAssignee> removed = call.getArgument(0);
            removed.forEach(rows::remove);
            return null;
        }).when(assignees).deleteAll(any());
        when(assignees.save(any())).thenAnswer(call -> {
            rows.add(call.getArgument(0));
            return call.getArgument(0);
        });
    }

    @Test
    void findsTheDomainHeadConfiguredUnderTheOtherSpelling() {
        store("CUSTOMER CARE", "P1");

        assertThat(service.isConfigured(INDIA, "Customer Care")).isTrue();
        assertThat(service.isConfigured(INDIA, "CUSTOMER CARE")).isTrue();
        assertThat(service.requireCdh(INDIA, "Customer Care", null).positionId()).isEqualTo("P1");
    }

    @Test
    void aDifferentDomainIsStillNotConfigured() {
        store("CUSTOMER CARE", "P1");

        assertThatThrownBy(() -> service.requireCdh(INDIA, "Finance", null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Domain Head is not configured");
    }

    @Test
    void thePageShowsTheSourceSpellingWithTheStoredPeople() {
        store("CUSTOMER CARE", "P1", "P2");

        DomainHeadPageView page = service.page(ADMIN, INDIA);

        assertThat(page.domains()).extracting(row -> row.domain() + ":" + row.status())
                .containsExactly("Customer Care:CONFIGURED", "Finance:MISSING");
        assertThat(page.domains().getFirst().assignees()).extracting(DomainHeadAssigneeView::positionId)
                .containsExactly("P1", "P2");
    }

    @Test
    void savingReusesTheStoredRowSoOldAndNewToolkitsShareIt() {
        store("CUSTOMER CARE", "P1");

        save("Customer Care", "P3");

        verify(mappings, never()).saveAndFlush(any());
        assertThat(stored()).containsExactly("CUSTOMER CARE:P3");
        assertThat(positions("CUSTOMER CARE")).containsExactly("P3");
        assertThat(positions("Customer Care")).containsExactly("P3");
    }

    @Test
    void clearingRemovesTheRowsStoredUnderTheOtherSpelling() {
        store("CUSTOMER CARE", "P1");

        save("Customer Care");

        assertThat(rows).isEmpty();
        assertThat(service.isConfigured(INDIA, "CUSTOMER CARE")).isFalse();
    }

    @Test
    void savingMergesADomainThatIsAlreadyStoredTwice() {
        store("CUSTOMER CARE", "P1");
        store("Customer Care", "P1", "P2");
        assertThat(positions("CUSTOMER CARE")).containsExactly("P1", "P2");

        save("Customer Care", "P2");

        assertThat(stored()).containsExactly("Customer Care:P2");
        assertThat(positions("CUSTOMER CARE")).containsExactly("P2");
    }

    @Test
    void aNewDomainIsStoredWithTheSourceSpelling() {
        store("CUSTOMER CARE", "P1");

        save("Finance", "P5");

        assertThat(stored()).containsExactly("CUSTOMER CARE:P1", "Finance:P5");
        assertThat(mappingRows).extracting(CenterDomainHead::getDomain)
                .containsExactly("CUSTOMER CARE", "Finance");
    }

    private void store(String domain, String... positionIds) {
        mappingRows.add(CenterDomainHead.create(INDIA, domain));
        int order = 0;
        for (String positionId : positionIds) {
            rows.add(CenterDomainHeadAssignee.create(INDIA, domain, positionId, order++));
        }
    }

    private void save(String domain, String... positionIds) {
        service.save(ADMIN, new SaveDomainHeadsRequest(
                INDIA, null, List.of(new SaveDomainHeadsRequest.Mapping(domain, List.of(positionIds)))));
    }

    private List<String> stored() {
        return rows.stream().map(row -> row.getDomain() + ":" + row.getPositionId()).toList();
    }

    private List<String> positions(String domain) {
        return service.liveCdhs(INDIA, domain).stream().map(WorkflowRouter.RoutedStep::positionId).toList();
    }
}
