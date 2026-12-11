package com.cmacgm.gbs.rst.api.governance.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import com.cmacgm.gbs.rst.api.common.web.RawQueryParameters;
import com.cmacgm.gbs.rst.api.exercise.api.dto.ExerciseSnapshot;
import com.cmacgm.gbs.rst.api.governance.api.dto.BenchmarkingQuery;
import com.cmacgm.gbs.rst.api.governance.api.dto.BenchmarkingView;
import com.cmacgm.gbs.rst.api.governance.api.dto.DashboardView;
import com.cmacgm.gbs.rst.api.governance.api.dto.RepositoryListQuery;
import com.cmacgm.gbs.rst.api.governance.api.dto.RepositoryListView;
import com.cmacgm.gbs.rst.api.governance.api.dto.SupportRepositoryQuery;
import com.cmacgm.gbs.rst.api.governance.api.dto.SupportRepositoryView;
import com.cmacgm.gbs.rst.api.governance.api.dto.ValidationWorkflowQuery;
import com.cmacgm.gbs.rst.api.governance.api.dto.ValidationWorkflowView;
import com.cmacgm.gbs.rst.api.governance.application.BenchmarkingService;
import com.cmacgm.gbs.rst.api.governance.application.DashboardService;
import com.cmacgm.gbs.rst.api.governance.application.GovernanceExcelService;
import com.cmacgm.gbs.rst.api.governance.application.RstRepositoryService;
import com.cmacgm.gbs.rst.api.governance.application.SupportRepositoryService;
import com.cmacgm.gbs.rst.api.governance.application.ValidationWorkflowService;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Governance report endpoints for LTH / HO / ADMIN.
 */
@RestController
@RequestMapping("/api/v1/governance")
public class GovernanceController {

    private final DashboardService dashboardService;
    private final RstRepositoryService rstRepository;
    private final SupportRepositoryService supportRepositoryService;
    private final ValidationWorkflowService validationWorkflowService;
    private final BenchmarkingService benchmarkingService;
    private final GovernanceExcelService excel;

    /**
     * Creates the governance controller.
     *
     * @param dashboardService completion, aging, and YTD capacity
     * @param rstRepository APPROVED Shared KPI repository
     * @param supportRepositoryService APPROVED Production Support repository
     * @param validationWorkflowService UNDER_REVIEW stuck-exercise list
     * @param benchmarkingService same-PL3 benchmarking
     */
    public GovernanceController(
            DashboardService dashboardService,
            RstRepositoryService rstRepository,
            SupportRepositoryService supportRepositoryService,
            ValidationWorkflowService validationWorkflowService,
            BenchmarkingService benchmarkingService,
            GovernanceExcelService excel) {
        this.dashboardService = dashboardService;
        this.rstRepository = rstRepository;
        this.supportRepositoryService = supportRepositoryService;
        this.validationWorkflowService = validationWorkflowService;
        this.benchmarkingService = benchmarkingService;
        this.excel = excel;
    }

    /**
     * Global dashboard metrics and center aging tables.
     *
     * Region and cluster filter only the domain drill-down. Cards and the center chart stay global.
     *
     * @param principal signed-in user
     * @param region selected region names
     * @param cluster selected cluster names of the signed-in user
     * @return dashboard payload
     */
    @GetMapping("/dashboard")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','GOVERNANCE','ADMIN')")
    public DashboardView dashboard(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) List<String> region,
            @RequestParam(required = false) List<String> cluster) {
        return dashboardService.build(principal.realCcgid(), region, cluster);
    }

    /**
     * RST repository Shared KPI rows for APPROVED Exercises, filtered on the server.
     *
     * @param exerciseCode optional exercise code contains
     * @param center optional exact GBS Center
     * @param domain optional exact domain
     * @param pl3Name optional exact PL3 name
     * @param toolkitName optional exact toolkit name
     * @param carrier optional exact carrier
     * @param site optional exact GBS Site
     * @param customerCountry optional customer countries; repeated query parameter
     * @param region optional region names; repeated query parameter
     * @param cluster optional cluster names of the signed-in user; repeated query parameter
     * @param sizingMonth optional exact sizing month ({@code YYYY-MM})
     * @param validatedFrom optional validated date from
     * @param validatedTo optional validated date to
     * @param page 1-based page
     * @param pageSize page size
     * @return one page of filtered rows and unfiltered dropdown options
     */
    @GetMapping("/repository")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','GOVERNANCE','ADMIN')")
    public RepositoryListView repository(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String exerciseCode,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String pl3Name,
            @RequestParam(required = false) String toolkitName,
            @RequestParam(required = false) String carrier,
            @RequestParam(required = false) String site,
            @RequestParam(required = false) List<String> region,
            @RequestParam(required = false) List<String> cluster,
            @RequestParam(required = false) String sizingMonth,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedFrom,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedTo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction,
            HttpServletRequest request) {
        return rstRepository.listApproved(
                principal.realCcgid(),
                new RepositoryListQuery(
                        exerciseCode,
                        center,
                        domain,
                        pl3Name,
                        toolkitName,
                        carrier,
                        site,
                        RawQueryParameters.values(request, "customerCountry"),
                        region,
                        cluster,
                        sizingMonth,
                        validatedFrom,
                        validatedTo),
                page,
                pageSize,
                sort,
                direction);
    }

    /**
     * Exports filtered RST Repository rows as Excel.
     */
    @GetMapping("/repository/export")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','GOVERNANCE','ADMIN')")
    public ResponseEntity<byte[]> exportRepository(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String exerciseCode,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String pl3Name,
            @RequestParam(required = false) String toolkitName,
            @RequestParam(required = false) String carrier,
            @RequestParam(required = false) String site,
            @RequestParam(required = false) List<String> region,
            @RequestParam(required = false) List<String> cluster,
            @RequestParam(required = false) String sizingMonth,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedFrom,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedTo,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction,
            HttpServletRequest request) {
        return excelResponse(
                excel.exportRepository(rstRepository.listApprovedAll(
                        principal.realCcgid(),
                        new RepositoryListQuery(
                                exerciseCode,
                                center,
                                domain,
                                pl3Name,
                                toolkitName,
                                carrier,
                                site,
                                RawQueryParameters.values(request, "customerCountry"),
                                region,
                                cluster,
                                sizingMonth,
                                validatedFrom,
                                validatedTo),
                        sort,
                        direction)),
                "rst-repository.xlsx");
    }

    /**
     * Frozen Toolkit snapshot for an APPROVED Exercise in RST Repository.
     *
     * @param exerciseId Exercise id
     * @return toolkit, subtasks, and Shared KPI lines at freeze time
     */
    @GetMapping("/repository/{exerciseId}/toolkit-info")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','GOVERNANCE','ADMIN')")
    public ExerciseSnapshot repositoryToolkitInfo(@PathVariable UUID exerciseId) {
        return rstRepository.toolkitInfo(exerciseId);
    }

    /**
     * Support repository activity rows for APPROVED Exercises, filtered on the server.
     * Totals and category mix follow the filtered rows; dropdown options do not shrink.
     *
     * @param exerciseCode optional Exercise No contains match
     * @param center optional exact GBS Center
     * @param domain optional exact domain
     * @param pl3Name optional exact PL3 name
     * @param categoryId optional catalog Category id
     * @param toolkitName optional exact toolkit name
     * @param carrier optional carrier contained in the Exercise KPI scope
     * @param site optional GBS Site contained in the Exercise KPI scope
     * @param customerCountry optional customer country contained in the Exercise KPI scope
     * @param sizingMonth optional exact sizing month ({@code YYYY-MM})
     * @param validatedFrom optional validated date from
     * @param validatedTo optional validated date to
     * @param page 1-based page
     * @param pageSize page size
     * @return one page of filtered rows, summaries from all matches, and unfiltered dropdown options
     */
    @GetMapping("/support-repository")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','GOVERNANCE','ADMIN')")
    public SupportRepositoryView supportRepository(
            @RequestParam(required = false) String exerciseCode,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String pl3Name,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) String toolkitName,
            @RequestParam(required = false) String carrier,
            @RequestParam(required = false) String site,
            @RequestParam(required = false) String customerCountry,
            @RequestParam(required = false) String sizingMonth,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedFrom,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedTo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction) {
        return supportRepositoryService.listApproved(
                new SupportRepositoryQuery(
                        exerciseCode,
                        center,
                        domain,
                        pl3Name,
                        categoryId,
                        toolkitName,
                        carrier,
                        site,
                        customerCountry,
                        sizingMonth,
                        validatedFrom,
                        validatedTo),
                page,
                pageSize,
                sort,
                direction);
    }

    /**
     * Exports filtered Support Repository rows as Excel.
     */
    @GetMapping("/support-repository/export")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','GOVERNANCE','ADMIN')")
    public ResponseEntity<byte[]> exportSupportRepository(
            @RequestParam(required = false) String exerciseCode,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String pl3Name,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) String toolkitName,
            @RequestParam(required = false) String carrier,
            @RequestParam(required = false) String site,
            @RequestParam(required = false) String customerCountry,
            @RequestParam(required = false) String sizingMonth,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedFrom,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedTo,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction) {
        return excelResponse(
                excel.exportSupportRepository(supportRepositoryService.listApprovedAll(
                        new SupportRepositoryQuery(
                                exerciseCode,
                                center,
                                domain,
                                pl3Name,
                                categoryId,
                                toolkitName,
                                carrier,
                                site,
                                customerCountry,
                                sizingMonth,
                                validatedFrom,
                                validatedTo),
                        sort,
                        direction)),
                "support-repository.xlsx");
    }

    /**
     * Same-PL3 benchmarking for the latest APPROVED Exercise per Center × Supervisor × PL3.
     * Cards follow all filtered matches; cascade paths do not shrink. Rows require {@code pl3Code}.
     *
     * @param exerciseCode optional exercise code contains
     * @param center optional exact GBS Center
     * @param domain optional exact domain
     * @param pl1 optional exact PL1
     * @param pl2 optional exact PL2
     * @param pl3Code required exact PL3 code for like-for-like rows
     * @param carrier optional exact carrier
     * @param site optional exact GBS Site
     * @param customerCountry optional customer country token contained in the KPI country
     * @param sizingMonth optional exact sizing month ({@code YYYY-MM})
     * @param validatedFrom optional validated date from
     * @param validatedTo optional validated date to
     * @param page 1-based page
     * @param pageSize page size
     * @return one page of rows, cards from all matches, and unfiltered cascade paths
     */
    @GetMapping("/benchmarking")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','GOVERNANCE','ADMIN')")
    public BenchmarkingView benchmarking(
            @RequestParam(required = false) String exerciseCode,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String pl1,
            @RequestParam(required = false) String pl2,
            @RequestParam(required = false) String pl3Code,
            @RequestParam(required = false) String carrier,
            @RequestParam(required = false) String site,
            @RequestParam(required = false) String customerCountry,
            @RequestParam(required = false) String sizingMonth,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedFrom,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedTo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction) {
        return benchmarkingService.listApproved(
                new BenchmarkingQuery(
                        exerciseCode,
                        center,
                        domain,
                        pl1,
                        pl2,
                        pl3Code,
                        carrier,
                        site,
                        customerCountry,
                        sizingMonth,
                        validatedFrom,
                        validatedTo),
                page,
                pageSize,
                sort,
                direction);
    }

    /**
     * Exports filtered Benchmarking rows as Excel.
     */
    @GetMapping("/benchmarking/export")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','GOVERNANCE','ADMIN')")
    public ResponseEntity<byte[]> exportBenchmarking(
            @RequestParam(required = false) String exerciseCode,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String pl1,
            @RequestParam(required = false) String pl2,
            @RequestParam(required = false) String pl3Code,
            @RequestParam(required = false) String carrier,
            @RequestParam(required = false) String site,
            @RequestParam(required = false) String customerCountry,
            @RequestParam(required = false) String sizingMonth,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedFrom,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate validatedTo,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction) {
        return excelResponse(
                excel.exportBenchmarking(benchmarkingService.listApprovedAll(
                        new BenchmarkingQuery(
                                exerciseCode,
                                center,
                                domain,
                                pl1,
                                pl2,
                                pl3Code,
                                carrier,
                                site,
                                customerCountry,
                                sizingMonth,
                                validatedFrom,
                                validatedTo),
                        sort,
                        direction)),
                "benchmarking.xlsx");
    }

    /**
     * UNDER_REVIEW Exercises waiting on Manager / CDH / LTH, filtered on the server.
     * Dropdown options do not shrink with the current filters.
     *
     * @param exerciseCode optional exercise code contains
     * @param center optional exact GBS Center
     * @param domain optional exact domain
     * @param pl3Name optional exact PL3 name
     * @param toolkitName optional exact toolkit name
     * @param carrier optional carrier contained in the Exercise KPI scope
     * @param site optional GBS Site contained in the Exercise KPI scope
     * @param customerCountry optional customer country contained in the Exercise KPI scope
     * @param currentStep optional exact current review step
     * @param currentOwner optional exact current owner CCGID
     * @param sizingMonth optional exact sizing month ({@code YYYY-MM})
     * @param agingMinDays optional minimum current-step wait in days
     * @param submittedFrom optional submitted date from
     * @param submittedTo optional submitted date to
     * @param page 1-based page
     * @param pageSize page size
     * @return one page of filtered rows and unfiltered dropdown options
     */
    @GetMapping("/validation-workflow")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','ADMIN')")
    public ValidationWorkflowView validationWorkflow(
            @RequestParam(required = false) String exerciseCode,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String pl3Name,
            @RequestParam(required = false) String toolkitName,
            @RequestParam(required = false) String carrier,
            @RequestParam(required = false) String site,
            @RequestParam(required = false) String customerCountry,
            @RequestParam(required = false) String currentStep,
            @RequestParam(required = false) String currentOwner,
            @RequestParam(required = false) String sizingMonth,
            @RequestParam(required = false) Integer agingMinDays,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate submittedFrom,
            @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate submittedTo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction) {
        return validationWorkflowService.listUnderReview(
                new ValidationWorkflowQuery(
                        exerciseCode,
                        center,
                        domain,
                        pl3Name,
                        toolkitName,
                        carrier,
                        site,
                        customerCountry,
                        currentStep,
                        currentOwner,
                        sizingMonth,
                        agingMinDays,
                        submittedFrom,
                        submittedTo),
                page,
                pageSize,
                sort,
                direction);
    }

    /**
     * Frozen Toolkit snapshot for an UNDER_REVIEW Exercise in Validation Workflow.
     *
     * @param exerciseId Exercise id
     * @return toolkit, subtasks, and Shared KPI lines at freeze time
     */
    @GetMapping("/validation-workflow/{exerciseId}/toolkit-info")
    @PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','ADMIN')")
    public ExerciseSnapshot validationWorkflowToolkitInfo(@PathVariable UUID exerciseId) {
        return validationWorkflowService.toolkitInfo(exerciseId);
    }

    private static ResponseEntity<byte[]> excelResponse(byte[] body, String filename) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(body);
    }
}
