package com.cmacgm.gbs.rst.api.timesheet.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.web.RawQueryParameters;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.delegation.application.PositionCoverage;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.SourceDataAccess;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.workforce.SourceCopy;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.ActiveSnapshots;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.CenterPerson;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.HierarchyCandidate;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/timesheet")
@PreAuthorize("hasAnyRole('AGENT','SUPERVISOR')")
public class TimesheetController {

    private final TimesheetReadService service;
    private final WorkforceRead workforce;
    private final PositionCoverage coverage;

    public TimesheetController(
            TimesheetReadService service, WorkforceRead workforce, PositionCoverage coverage) {
        this.service = service;
        this.workforce = workforce;
        this.coverage = coverage;
    }

    @GetMapping("/active")
    public ActiveSnapshots active() {
        return service.activeSnapshots();
    }

    /**
     * Pages people in a Center.
     *
     * @param principal current user
     * @param center optional Center; defaults to the identity Center
     * @param q optional name / email / CCGID fragment
     * @param page 1-based page
     * @param pageSize page size
     * @return people
     */
    @GetMapping("/people")
    @PreAuthorize("hasAnyRole('AGENT','SUPERVISOR','SR_MANAGER','DOMAIN_HEAD','LOCAL_TRANSFORMATION_HEAD','GOVERNANCE','ADMIN')")
    public PageResponse<OrgPersonView> people(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        String resolved = resolveCenter(principal, center);
        PageResponse<CenterPerson> people = workforce.peopleInCenter(resolved, q, page, pageSize);
        return new PageResponse<>(
                people.items().stream()
                        .map(person -> new OrgPersonView(
                                person.positionId(), person.ccgid(), person.name(), person.email()))
                        .toList(),
                people.page(),
                people.pageSize(),
                people.total(),
                people.totalPages());
    }

    @GetMapping("/toolkit-hierarchy")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public List<HierarchyCandidate> toolkitHierarchy(
            @AuthenticationPrincipal RstPrincipal principal) {
        return supervisorHierarchy(principal);
    }

    @GetMapping("/shared-kpi-candidates")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public SharedKpiCandidates sharedKpiCandidates(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam String pl3Code,
            @RequestParam(required = false) String supervisorPositionId,
            HttpServletRequest request) {
        List<HierarchyCandidate> hierarchy = supervisorHierarchy(principal);
        var positions = hierarchy.stream()
                .filter(item -> item.pl3Code().equals(pl3Code))
                .map(HierarchyCandidate::supervisorPositionId)
                .distinct()
                .toList();
        String resolvedPosition;
        if (supervisorPositionId == null || supervisorPositionId.isBlank()) {
            if (positions.size() != 1) {
                throw new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "ambiguous-supervisor-position",
                        "supervisorPositionId is required when PL3 belongs to multiple positions.");
            }
            resolvedPosition = positions.getFirst();
        } else {
            resolvedPosition = supervisorPositionId;
        }
        if (!positions.contains(resolvedPosition)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "timesheet-out-of-scope",
                    SourceCopy.supervisorScopeNotOwned());
        }
        String center = hierarchy.stream()
                .filter(item -> item.supervisorPositionId().equals(resolvedPosition)
                        && item.pl3Code().equals(pl3Code))
                .map(HierarchyCandidate::center)
                .findFirst()
                .orElse(principal.center());
        var countries = workforce.countries(center, resolvedPosition, pl3Code);
        // A List conversion would split "HONG KONG SAR, CHINA" into two countries.
        var selected = RawQueryParameters.values(request, "customerCountry");
        var items = workforce.kpis(center, resolvedPosition, pl3Code, selected).stream()
                .map(item -> new SharedKpiItem(
                        item.carrier(), item.site(), item.customerCountry(), item.deliveryHc()))
                .toList();
        return new SharedKpiCandidates(
                workforce.requireKpi(center).syncDate(), countries, items);
    }

    public record SharedKpiCandidates(
            LocalDate syncDate, List<String> customerCountries, List<SharedKpiItem> items) {
    }

    public record SharedKpiItem(
            String carrier, String site, String customerCountry, BigDecimal deliveryHc) {
    }

    /**
     * One bindable person in a Center.
     *
     * @param positionId emp or occupied management position
     * @param ccgid identity
     * @param name display name
     * @param email Timesheet emp_email
     */
    public record OrgPersonView(String positionId, String ccgid, String name, String email) {
    }

    /**
     * Hierarchy the caller may map a Toolkit onto. Position coverage uses the
     * occupant's scopes and still includes the covered position when it is vacant.
     *
     * @param principal caller
     * @return scopes
     */
    private List<HierarchyCandidate> supervisorHierarchy(RstPrincipal principal) {
        String subject = coverage.subjectCcgid(principal.ccgid(), "SUPERVISOR");
        var hierarchy = new ArrayList<>(workforce.supervisorHierarchy(subject));
        String covered = coverage.positionId("SUPERVISOR");
        if (covered != null) {
            for (HierarchyCandidate candidate : workforce.hierarchyForPosition(covered)) {
                if (!hierarchy.contains(candidate)) {
                    hierarchy.add(candidate);
                }
            }
        }
        return hierarchy;
    }

    private static String resolveCenter(RstPrincipal principal, String requested) {
        if (SourceDataAccess.centerScoped(principal)) {
            return SourceDataAccess.visibleCenter(principal, requested);
        }
        String identity = principal == null || principal.center() == null || principal.center().isBlank()
                ? null
                : principal.center().trim();
        String query = requested == null || requested.isBlank() ? null : requested.trim();
        boolean admin = principal != null && principal.roles() != null && principal.roles().contains("ADMIN");
        if (!admin && identity != null && query != null && !identity.equals(query)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "timesheet-center-forbidden",
                    "The requested Center is not the current identity Center.");
        }
        String center = query != null ? query : identity;
        if (center == null) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "identity-center-missing",
                    "Current identity has no Center.");
        }
        return center;
    }
}
