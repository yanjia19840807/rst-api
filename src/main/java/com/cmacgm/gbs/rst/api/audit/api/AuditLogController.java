package com.cmacgm.gbs.rst.api.audit.api;

import java.time.Instant;

import com.cmacgm.gbs.rst.api.audit.api.dto.AuditEventRow;
import com.cmacgm.gbs.rst.api.audit.application.AuditLogService;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin browse of append-only audit events.
 */
@RestController
@RequestMapping("/api/v1/admin/audit-events")
@PreAuthorize("hasRole('ADMIN')")
public class AuditLogController {

    private final AuditLogService service;

    /**
     * @param service audit browse
     */
    public AuditLogController(AuditLogService service) {
        this.service = service;
    }

    /**
     * Newest first. Each bound is optional. {@code to} is exclusive.
     *
     * @param from inclusive start, or omitted for no lower bound
     * @param to exclusive end, or omitted for no upper bound
     * @param entityType aggregate name
     * @param action action name
     * @param q person name or CCGID, matched on actor and subject
     * @param page 1-based page
     * @param pageSize 10, 25, or 50
     * @return one page
     */
    @GetMapping
    public PageResponse<AuditEventRow> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return service.search(from, to, entityType, action, q, page, pageSize);
    }
}
