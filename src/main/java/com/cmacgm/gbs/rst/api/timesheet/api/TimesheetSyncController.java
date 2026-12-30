package com.cmacgm.gbs.rst.api.timesheet.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService.FileDownload;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.SourceDataAccess;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSnapshotBrowseService;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSnapshotBrowseService.AssignmentView;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSnapshotBrowseService.KpiView;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSnapshotBrowseService.OccupancyView;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSnapshotBrowseService.PersonView;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSnapshotBrowseService.PositionView;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSnapshotBrowseService.ScopeView;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSnapshotBrowseService.SnapshotFilters;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService.AlertConfig;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService.SharePointSyncRequest;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService.SharePointSyncStatus;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService.Overview;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService.RunDetail;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetSyncAdminService.RunHeader;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * LTH / ADMIN Timesheet sync monitor and upload.
 */
@RestController
@RequestMapping("/api/v1/timesheet/sync")
@PreAuthorize("hasAnyRole('LOCAL_TRANSFORMATION_HEAD','ADMIN')")
public class TimesheetSyncController {

    private final TimesheetSyncAdminService admin;
    private final TimesheetSnapshotBrowseService snapshots;
    private final CenterSourceService centerSources;

    /**
     * @param admin monitor
     * @param snapshots ACTIVE computed tables
     * @param centerSources center source mode
     */
    public TimesheetSyncController(
            TimesheetSyncAdminService admin,
            TimesheetSnapshotBrowseService snapshots,
            CenterSourceService centerSources) {
        this.admin = admin;
        this.snapshots = snapshots;
        this.centerSources = centerSources;
    }

    @GetMapping
    public Overview overview(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String sourceType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction) {
        return admin.overview(
                kind, status, center, sourceType, dateFrom, dateTo, page, pageSize, sort, direction, principal);
    }

    @GetMapping("/tables/filters")
    public SnapshotFilters tableFilters(@AuthenticationPrincipal RstPrincipal principal) {
        SnapshotFilters filters = snapshots.filters();
        if (!SourceDataAccess.centerScoped(principal)) {
            return new SnapshotFilters(
                    filters.peopleCenters().stream().filter(centerSources::timesheetReadable).toList(),
                    filters.scopeCenters().stream().filter(centerSources::timesheetReadable).toList(),
                    filters.scopeDomains());
        }
        String own = SourceDataAccess.ownCenter(principal);
        if (!centerSources.timesheetReadable(own)) {
            return new SnapshotFilters(List.of(), List.of(), List.of());
        }
        return new SnapshotFilters(
                filters.peopleCenters().stream().filter(own::equals).toList(),
                filters.scopeCenters().stream().filter(own::equals).toList(),
                filters.scopeDomains());
    }

    @GetMapping("/tables/people")
    public PageResponse<PersonView> people(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return snapshots.people(center(principal, center), q, page, pageSize);
    }

    @GetMapping("/tables/positions")
    public PageResponse<PositionView> positions(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return snapshots.positions(center(principal, center), q, page, pageSize);
    }

    @GetMapping("/tables/occupancies")
    public PageResponse<OccupancyView> occupancies(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return snapshots.occupancies(center(principal, center), q, page, pageSize);
    }

    @GetMapping("/tables/scopes")
    public PageResponse<ScopeView> scopes(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String supervisor,
            @RequestParam(required = false) String pl3Code,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return snapshots.scopes(center(principal, center), supervisor, pl3Code, page, pageSize);
    }

    @GetMapping("/tables/assignments")
    public PageResponse<AssignmentView> assignments(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String agent,
            @RequestParam(required = false) String supervisor,
            @RequestParam(required = false) String pl3Code,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return snapshots.assignments(center(principal, center), agent, supervisor, pl3Code, page, pageSize);
    }

    @GetMapping("/tables/kpis")
    public PageResponse<KpiView> kpis(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String supervisor,
            @RequestParam(required = false) String pl3Code,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return snapshots.kpis(center(principal, center), supervisor, pl3Code, page, pageSize);
    }

    @GetMapping("/alert")
    public AlertConfig alert(@AuthenticationPrincipal RstPrincipal principal) {
        SourceDataAccess.requireGlobal(principal);
        return admin.alert();
    }

    @PutMapping("/alert")
    public AlertConfig saveAlert(
            @AuthenticationPrincipal RstPrincipal principal, @RequestBody AlertConfig request) {
        SourceDataAccess.requireGlobal(principal);
        return admin.saveAlert(principal, request);
    }

    /**
     * Pulls the latest Daily and Monthly files from the configured SharePoint folder.
     * Admin only. The call returns while each center is still syncing.
     */
    /**
     * @param request selected kinds, {@code DAILY} and {@code MONTHLY}
     * @return running status
     */
    @PostMapping("/sharepoint")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SharePointSyncStatus startSharePoint(
            @AuthenticationPrincipal RstPrincipal principal, @RequestBody SharePointSyncRequest request) {
        return admin.startSharePointSync(
                principal,
                request == null ? null : request.kinds(),
                request == null ? null : request.centers());
    }

    /**
     * @param principal global admin
     * @return whether the manual SharePoint sync is still running
     */
    @GetMapping("/sharepoint")
    public SharePointSyncStatus sharePoint(@AuthenticationPrincipal RstPrincipal principal) {
        return admin.sharePointSyncStatus(principal);
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(
            @AuthenticationPrincipal RstPrincipal principal, @PathVariable UUID id) {
        FileDownload file = admin.downloadSource(id, principal);
        String fileName = file.fileName().replace("\"", "");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(file.content());
    }

    @GetMapping("/{id}")
    public RunDetail run(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String code) {
        return admin.run(id, page, pageSize, q, code, principal);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public RunHeader upload(
            @AuthenticationPrincipal RstPrincipal principal, @RequestParam("file") MultipartFile file) {
        return admin.upload(file, principal);
    }

    private String center(RstPrincipal principal, String requested) {
        String visible = SourceDataAccess.visibleCenter(principal, requested);
        if (visible != null && !visible.isBlank() && !centerSources.timesheetReadable(visible)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "source-mode-mismatch",
                    "This Center uses MyHR and SKPI. Timesheet Monthly is not read.");
        }
        return visible;
    }
}
