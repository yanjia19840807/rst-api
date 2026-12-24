package com.cmacgm.gbs.rst.api.toolkit.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import com.cmacgm.gbs.rst.api.delegation.application.PositionCoverage;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.CreateToolkitRequest;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitLatestStateView;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitListView;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitResponse;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.ToolkitScopeAgentsView;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.UpdateToolkitRequest;
import com.cmacgm.gbs.rst.api.toolkit.api.dto.WriteSubtaskRequest;
import com.cmacgm.gbs.rst.api.toolkit.application.ToolkitExportService;
import com.cmacgm.gbs.rst.api.toolkit.application.ToolkitExportService.ExportFile;
import com.cmacgm.gbs.rst.api.toolkit.application.ToolkitLatestStateService;
import com.cmacgm.gbs.rst.api.toolkit.application.ToolkitService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/toolkits")
public class ToolkitController {

    private final ToolkitService toolkits;
    private final ToolkitExportService exports;
    private final ToolkitLatestStateService latestState;
    private final PositionCoverage coverage;

    public ToolkitController(
            ToolkitService toolkits,
            ToolkitExportService exports,
            ToolkitLatestStateService latestState,
            PositionCoverage coverage) {
        this.toolkits = toolkits;
        this.exports = exports;
        this.latestState = latestState;
        this.coverage = coverage;
    }

    private String agent(RstPrincipal principal) {
        return coverage.subjectCcgid(principal.ccgid(), "AGENT");
    }

    private String supervisor(RstPrincipal principal) {
        return coverage.subjectCcgid(principal.ccgid(), "SUPERVISOR");
    }

    @GetMapping
    @PreAuthorize("hasRole('AGENT')")
    public List<ToolkitResponse> available(@AuthenticationPrincipal RstPrincipal principal) {
        return toolkits.listAvailable(agent(principal));
    }

    /**
     * Lists Toolkits the current principal can manage, filtered on the server.
     *
     * @param principal authenticated manager
     * @param name optional toolkit name contains
     * @param pl3Name optional exact PL3 name
     * @param pl3Code optional exact PL3 code
     * @param page 1-based page
     * @param pageSize page size
     * @return one page of toolkits and unfiltered scope options
     */
    @GetMapping("/managed")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitListView managed(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String pl3Name,
            @RequestParam(required = false) String pl3Code,
            @RequestParam(required = false) String center,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String carrier,
            @RequestParam(required = false) String site,
            @RequestParam(required = false) String customerCountry,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction) {
        return toolkits.listManaged(
                supervisor(principal),
                name,
                pl3Name,
                pl3Code,
                center,
                domain,
                carrier,
                site,
                customerCountry,
                enabled,
                page,
                pageSize,
                sort,
                direction);
    }

    /**
     * Agents who can currently use a Toolkit for the selected Supervisor position and PL3.
     *
     * @param principal authenticated manager
     * @param center GBS center
     * @param supervisorPositionId supervisor position
     * @param pl3Code process
     * @param query optional name, CCGID, or position contains
     * @param page 1-based page
     * @param pageSize page size
     * @param sort name, ccgid, or positionId
     * @param direction asc or desc
     * @return one page of derived Agents
     */
    @GetMapping("/scope-agents")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitScopeAgentsView scopeAgents(
            @AuthenticationPrincipal RstPrincipal principal,
            @RequestParam String center,
            @RequestParam String supervisorPositionId,
            @RequestParam String pl3Code,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction) {
        return toolkits.scopeAgents(
                supervisor(principal),
                center,
                supervisorPositionId,
                pl3Code,
                query,
                page,
                pageSize,
                sort,
                direction);
    }

    @GetMapping("/{id}/export")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ResponseEntity<byte[]> export(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id,
            @RequestParam(required = false) List<String> sections) {
        ExportFile file = exports.export(supervisor(principal), id, sections);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(file.body());
    }

    /**
     * Returns Toolkit latest Associated Data, canonical volume, and related Exercises.
     *
     * @param principal authenticated Supervisor
     * @param id Toolkit id
     * @return latest-state view
     */
    @GetMapping("/{id}/latest-state")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitLatestStateView latestState(
            @AuthenticationPrincipal RstPrincipal principal, @PathVariable UUID id) {
        return latestState.get(supervisor(principal), id);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('AGENT','SUPERVISOR')")
    public ToolkitResponse detail(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id) {
        return toolkits.detail(supervisor(principal), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitResponse create(
            @AuthenticationPrincipal RstPrincipal principal,
            @Valid @RequestBody CreateToolkitRequest request) {
        return toolkits.create(supervisor(principal), request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitResponse update(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateToolkitRequest request) {
        return toolkits.update(supervisor(principal), id, request);
    }

    @PostMapping("/{id}/enable")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitResponse enable(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id) {
        return toolkits.setEnabled(supervisor(principal), id, true);
    }

    @PostMapping("/{id}/disable")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitResponse disable(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id) {
        return toolkits.setEnabled(supervisor(principal), id, false);
    }

    @PostMapping("/{id}/subtasks")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitResponse addSubtask(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id,
            @Valid @RequestBody WriteSubtaskRequest request) {
        return toolkits.addSubtask(supervisor(principal), id, request);
    }

    @PutMapping("/{id}/subtasks/{subtaskId}")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitResponse renameSubtask(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID subtaskId,
            @Valid @RequestBody WriteSubtaskRequest request) {
        return toolkits.renameSubtask(supervisor(principal), id, subtaskId, request);
    }

    @PostMapping("/{id}/subtasks/{subtaskId}/enable")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitResponse enableSubtask(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID subtaskId) {
        return toolkits.setSubtaskEnabled(supervisor(principal), id, subtaskId, true);
    }

    @PostMapping("/{id}/subtasks/{subtaskId}/disable")
    @PreAuthorize("hasRole('SUPERVISOR')")
    public ToolkitResponse disableSubtask(
            @AuthenticationPrincipal RstPrincipal principal,
            @PathVariable UUID id,
            @PathVariable UUID subtaskId) {
        return toolkits.setSubtaskEnabled(supervisor(principal), id, subtaskId, false);
    }
}
