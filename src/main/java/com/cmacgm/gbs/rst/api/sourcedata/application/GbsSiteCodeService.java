package com.cmacgm.gbs.rst.api.sourcedata.application;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.security.RstCenters;
import com.cmacgm.gbs.rst.api.sourcedata.domain.GbsSiteCode;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.GbsSiteCodeRepository;
import com.cmacgm.gbs.rst.api.timesheet.domain.TimesheetSyncErrorCode;

/**
 * Maintains the SKPI office name to 5-character site code map.
 */
@Service
public class GbsSiteCodeService {

    private static final Pattern SITE_CODE = Pattern.compile("[A-Z0-9]{5}");

    private final GbsSiteCodeRepository sites;
    private final AuditRecorder audits;

    /**
     * @param sites site map
     * @param audits who changed each mapping
     */
    public GbsSiteCodeService(GbsSiteCodeRepository sites, AuditRecorder audits) {
        this.sites = sites;
        this.audits = audits;
    }

    /**
     * @return every office mapping
     */
    public List<GbsSiteCode> list() {
        return sites.findAllByOrderByGbsSiteAsc();
    }

    /**
     * Creates or replaces one office mapping. The office name is the key.
     *
     * @param gbsSite SKPI office
     * @param siteCode 5-character site
     * @param center GBS center
     * @return saved row
     */
    @Transactional
    public GbsSiteCode save(String gbsSite, String siteCode, String center) {
        String office = SourceValues.upper(gbsSite, 80);
        String code = SourceValues.upper(siteCode, 5);
        String canonical = RstCenters.canonicalize(center);
        if (office == null) {
            throw bad("GBS site is required.");
        }
        if (code == null || !SITE_CODE.matcher(code).matches()) {
            throw bad("Site code must be 5 letters or digits.");
        }
        if (canonical == null) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, TimesheetSyncErrorCode.UNKNOWN_CENTER.code(), "Unknown center.");
        }
        GbsSiteCode existing = sites.findById(office).orElse(null);
        AuditDetail detail = AuditDetail.builder()
                .change("Site code", existing == null ? null : existing.getSiteCode(), code)
                .change("Center", existing == null ? null : existing.getCenter(), canonical)
                .build();
        GbsSiteCode row = existing == null ? GbsSiteCode.create(office, code, canonical) : existing;
        row.replace(code, canonical);
        GbsSiteCode saved = sites.save(row);
        if (detail != null) {
            audits.recordCurrent(
                    AuditObject.siteMapping(office),
                    existing == null ? AuditAction.CREATE : AuditAction.UPDATE,
                    detail);
        }
        return saved;
    }

    /**
     * @param gbsSite SKPI office
     */
    @Transactional
    public void delete(String gbsSite) {
        String office = SourceValues.upper(gbsSite, 80);
        GbsSiteCode row = office == null ? null : sites.findById(office).orElse(null);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Site mapping not found.");
        }
        sites.delete(row);
        audits.recordCurrent(
                AuditObject.siteMapping(office),
                AuditAction.DELETE,
                AuditDetail.builder()
                        .change("Site code", row.getSiteCode(), null)
                        .change("Center", row.getCenter(), null)
                        .build());
    }

    private static ApiException bad(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, TimesheetSyncErrorCode.INVALID_HEADER.code(), message);
    }
}
