package com.cmacgm.gbs.rst.api.delegation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.delegation.api.dto.AssignDelegationRequest;
import com.cmacgm.gbs.rst.api.delegation.api.dto.CreateDelegationRequest;
import com.cmacgm.gbs.rst.api.delegation.api.dto.DelegationView;
import com.cmacgm.gbs.rst.api.delegation.api.dto.PositionAssignmentView;
import com.cmacgm.gbs.rst.api.delegation.domain.Delegation;
import com.cmacgm.gbs.rst.api.delegation.persistence.DelegationRepository;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DelegationServiceTests {

    @Mock
    private DelegationRepository delegations;

    @Mock
    private WorkforceRead workforce;

    @Mock
    private AuditRecorder audits;

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-04T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void localTransformationHeadReadsItsEmployeeSeat() {
        when(workforce.heldPositionIds("S00683842")).thenReturn(List.of("701043"));
        when(delegations.findBySubjectPositionIdIn(List.of("701043"))).thenReturn(List.of());
        when(workforce.roleTypesByPosition(List.of("701043"))).thenReturn(Map.of("701043", List.of("AGENT")));
        when(workforce.occupants(List.of("701043")))
                .thenReturn(Map.of("701043", new TimesheetReadService.Occupant("701043", "S00683842", "HE Allen")));
        DelegationService service = service();
        RstPrincipal lth = principal("S00683842", Set.of(RstRoles.LOCAL_TRANSFORMATION_HEAD));

        assertThat(service.seats(lth))
                .extracting(PositionAssignmentView::positionId, PositionAssignmentView::roles)
                .containsExactly(tuple("701043", List.of()));
    }

    @Test
    void governanceAndAdminReadTheirEmployeeSeat() {
        when(workforce.heldPositionIds("HO001")).thenReturn(List.of("880001"));
        when(delegations.findBySubjectPositionIdIn(List.of("880001"))).thenReturn(List.of());
        when(workforce.roleTypesByPosition(List.of("880001"))).thenReturn(Map.of("880001", List.of("AGENT")));
        when(workforce.occupants(List.of("880001")))
                .thenReturn(Map.of("880001", new TimesheetReadService.Occupant("880001", "HO001", "Head Office")));
        DelegationService service = service();
        RstPrincipal governance = principal("HO001", Set.of(RstRoles.GOVERNANCE));
        RstPrincipal admin = principal("ADMIN001", Set.of(RstRoles.ADMIN));

        assertThat(service.seats(governance))
                .extracting(PositionAssignmentView::positionId)
                .containsExactly("880001");
        assertThat(service.seats(admin)).isEmpty();
        assertThatThrownBy(() -> service.create(
                        governance, new CreateDelegationRequest(null, List.of("S00000001"), null, null)))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).code())
                .isEqualTo("delegation-grant-forbidden");
        assertThatThrownBy(() -> service.create(
                        admin, new CreateDelegationRequest(null, List.of("S00000001"), null, null)))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).code())
                .isEqualTo("delegation-grant-forbidden");
    }

    @Test
    void expandedUserStillReadsItsOrganizationSeat() {
        when(workforce.heldPositionIds("S1")).thenReturn(List.of("182164"));
        when(delegations.findBySubjectPositionIdIn(List.of("182164"))).thenReturn(List.of());
        when(workforce.roleTypesByPosition(List.of("182164")))
                .thenReturn(Map.of("182164", List.of("SUPERVISOR")));
        when(workforce.occupants(List.of("182164")))
                .thenReturn(Map.of("182164", new TimesheetReadService.Occupant("182164", "S1", "Supervisor")));
        DelegationService service = service();
        RstPrincipal supervisor = principal(
                "S1", Set.of(RstRoles.SUPERVISOR, RstRoles.LOCAL_TRANSFORMATION_HEAD));

        assertThat(service.seats(supervisor))
                .extracting(PositionAssignmentView::positionId, PositionAssignmentView::roles)
                .containsExactly(tuple("182164", List.of("SUPERVISOR")));
    }

    @Test
    void assignmentsHidePositionsWithoutARoleUnlessTheyHaveOpenCoverage() {
        List<String> ids = List.of("P-AGENT", "P-NONE", "P-COVERED");
        when(workforce.positionIdsInCenter("GBS CHINA")).thenReturn(ids);
        when(workforce.roleTypesByPosition(ids)).thenReturn(Map.of("P-AGENT", List.of("AGENT")));
        when(workforce.occupants(ids)).thenReturn(Map.of());
        when(delegations.findBySubjectPositionIdIn(ids)).thenReturn(List.of(Delegation.assignPosition(
                "P-COVERED", Set.of("AGENT"), "P-COVERED", "P-COVERED", "D1", "Delegate",
                "GBS CHINA", "LTH1", "Lth", null, null, clock.instant())));

        assertThat(service().assignments(principal("LTH1", Set.of(RstRoles.LOCAL_TRANSFORMATION_HEAD))))
                .extracting(PositionAssignmentView::positionId, row -> row.delegations().size())
                .containsExactly(tuple("P-AGENT", 0), tuple("P-COVERED", 1));
    }

    @Test
    void assigningAPositionWithoutARoleIsRejected() {
        when(workforce.positionIdsInCenter("GBS CHINA")).thenReturn(List.of("P-NONE"));
        when(workforce.roleTypesOfPosition("P-NONE")).thenReturn(List.of());

        assertThatThrownBy(() -> service().assign(
                        principal("LTH1", Set.of(RstRoles.LOCAL_TRANSFORMATION_HEAD)),
                        new AssignDelegationRequest("P-NONE", List.of("D1"), null, null)))
                .isInstanceOf(ApiException.class)
                .hasMessage("This position has no role to delegate.")
                .extracting(ex -> ((ApiException) ex).code())
                .isEqualTo("delegation-position-without-role");
        verify(delegations, never()).save(any());
    }

    @Test
    void ownGrantSkipsAHeldPositionWithoutARole() {
        OrgPerson delegate = mock(OrgPerson.class);
        when(delegate.getName()).thenReturn("Delegate");
        when(workforce.heldPositionIds("S1")).thenReturn(List.of("P-SUP", "P-NONE"));
        when(workforce.roleTypesByPosition(List.of("P-SUP", "P-NONE")))
                .thenReturn(Map.of("P-SUP", List.of("SUPERVISOR")));
        when(workforce.roleTypesOfPosition("P-SUP")).thenReturn(List.of("SUPERVISOR"));
        when(workforce.findActivePerson("D1")).thenReturn(Optional.of(delegate));
        when(workforce.personInCenter("D1", "GBS CHINA")).thenReturn(true);
        when(delegations.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        audits = mock(AuditRecorder.class, RETURNS_DEEP_STUBS);

        assertThat(service().create(
                        principal("S1", Set.of(RstRoles.SUPERVISOR)),
                        new CreateDelegationRequest(null, List.of("D1"), null, null)))
                .extracting(DelegationView::subjectPositionId)
                .containsExactly("P-SUP");
    }

    private DelegationService service() {
        return new DelegationService(delegations, workforce, audits, clock);
    }

    private static RstPrincipal principal(String ccgid, Set<String> roles) {
        return new RstPrincipal(ccgid, ccgid, ccgid + "@cma-cgm.com", roles, Set.of(), "GBS CHINA");
    }
}
