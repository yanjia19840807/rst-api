package com.cmacgm.gbs.rst.api.sourcedata.application;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.security.RstCenters;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.CenterSourceRepository;
import com.cmacgm.gbs.rst.api.timesheet.domain.TimesheetSyncErrorCode;

/**
 * Reads and updates which centers use Timesheet and which use MyHR + SKPI.
 */
@Service
public class CenterSourceService {

    private final CenterSourceRepository sources;

    /**
     * @param sources center source rows
     */
    public CenterSourceService(CenterSourceRepository sources) {
        this.sources = sources;
    }

    /**
     * @return every configured center
     */
    public List<CenterSource> list() {
        return sources.findAll();
    }

    /**
     * @param center GBS center
     * @return configured row
     */
    public CenterSource require(String center) {
        String canonical = RstCenters.canonicalize(center);
        if (canonical == null) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, TimesheetSyncErrorCode.UNKNOWN_CENTER.code(), "Unknown center.");
        }
        return sources.findById(canonical)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.BAD_REQUEST, TimesheetSyncErrorCode.UNKNOWN_CENTER.code(), "Unknown center."));
    }

    /**
     * @param center GBS center
     * @return configured row, or null when the center is unknown or not configured
     */
    public CenterSource find(String center) {
        String canonical = RstCenters.canonicalize(center);
        return canonical == null ? null : sources.findById(canonical).orElse(null);
    }

    /**
     * @param center GBS center
     * @return TIMESHEET when the center is unknown or configured that way
     */
    public String sourceMode(String center) {
        String canonical = RstCenters.canonicalize(center);
        if (canonical == null) {
            return CenterSource.TIMESHEET;
        }
        return sources.findById(canonical)
                .map(CenterSource::getSourceMode)
                .orElse(CenterSource.TIMESHEET);
    }

    /**
     * @param mode TIMESHEET or MYHR_SKPI
     * @return canonical centers using that mode
     */
    public Set<String> centersWith(String mode) {
        return sources.findAll().stream()
                .filter(row -> mode.equals(row.getSourceMode()))
                .map(CenterSource::getCenter)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * @param mode TIMESHEET or MYHR_SKPI
     * @return centers whose pending switch targets that mode
     */
    public Set<String> pendingCenters(String mode) {
        return sources.findAll().stream()
                .filter(row -> mode.equals(row.getPendingSourceMode()))
                .map(CenterSource::getCenter)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Centers that currently use this source, plus centers pending a switch onto it.
     *
     * @param mode TIMESHEET or MYHR_SKPI
     * @return canonical centers
     */
    public Set<String> readableCenters(String mode) {
        Set<String> centers = new LinkedHashSet<>(centersWith(mode));
        centers.addAll(pendingCenters(mode));
        return centers;
    }

    /**
     * @param center GBS center
     * @return true when Timesheet Daily/Monthly may be read or synced for this Center
     */
    public boolean timesheetReadable(String center) {
        String canonical = RstCenters.canonicalize(center);
        return canonical != null && readableCenters(CenterSource.TIMESHEET).contains(canonical);
    }

    /**
     * @param center GBS center
     * @return true when MyHR/SKPI may be read or synced for this Center
     */
    public boolean myHrReadable(String center) {
        String canonical = RstCenters.canonicalize(center);
        return canonical != null && readableCenters(CenterSource.MYHR_SKPI).contains(canonical);
    }

    /**
     * Centers a manual sync of this source may update: the centers already on it,
     * plus centers pending a switch onto it.
     *
     * @param mode TIMESHEET or MYHR_SKPI
     * @param requested centers chosen in the sync dialog
     * @return canonical centers
     */
    public Set<String> requireSyncCenters(String mode, List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    TimesheetSyncErrorCode.INVALID_HEADER.code(),
                    "Select at least one center.");
        }
        Set<String> allowed = new LinkedHashSet<>();
        allowed.addAll(centersWith(mode));
        allowed.addAll(pendingCenters(mode));
        Set<String> chosen = new LinkedHashSet<>();
        for (String raw : requested) {
            String canonical = RstCenters.canonicalize(raw);
            if (canonical == null || !allowed.contains(canonical)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        TimesheetSyncErrorCode.UNKNOWN_CENTER.code(),
                        "Select a center that uses this source or is pending a switch to it.");
            }
            chosen.add(canonical);
        }
        return Set.copyOf(chosen);
    }

    /**
     * Records one synced kind of a pending switch. The center keeps its current source
     * until {@link #completeSwitch(String)}. A center that is not pending this mode is
     * left unchanged.
     *
     * @param center GBS center
     * @param mode TIMESHEET or MYHR_SKPI
     * @param orgKind Daily or MyHR when true; Monthly or SKPI when false
     * @return true when both kinds have synced and the switch can be confirmed
     */
    @Transactional
    public boolean noteKindSynced(String center, String mode, boolean orgKind) {
        String canonical = RstCenters.canonicalize(center);
        if (canonical == null) {
            return false;
        }
        CenterSource row = sources.findById(canonical).orElse(null);
        if (row == null || !mode.equals(row.getPendingSourceMode())) {
            return false;
        }
        if (orgKind) {
            row.setPendingOrgReady(true);
        } else {
            row.setPendingKpiReady(true);
        }
        sources.save(row);
        return row.readyToSwitch();
    }

    /**
     * Moves a center onto its pending source. Both kinds of that source must have synced.
     *
     * @param center GBS center
     * @return saved row
     */
    @Transactional
    public CenterSource completeSwitch(String center) {
        CenterSource row = requireReady(center);
        row.setSourceMode(row.getPendingSourceMode());
        row.clearPending();
        return sources.save(row);
    }

    /**
     * @param center GBS center
     * @return the row of a center whose pending source is ready
     */
    public CenterSource requireReady(String center) {
        CenterSource row = require(center);
        if (!row.readyToSwitch()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "source-switch-not-ready",
                    row.getCenter() + " has no switch that is ready. Both files of the new source must sync first.");
        }
        return row;
    }

    /**
     * Records a pending switch. The current mode keeps being read until both kinds
     * of the new source sync and an ADMIN confirms the switch. Choosing the current
     * mode cancels a pending switch.
     *
     * @param center GBS center
     * @param mode TIMESHEET or MYHR_SKPI
     * @return saved row
     */
    @Transactional
    public CenterSource update(String center, String mode) {
        String canonical = RstCenters.canonicalize(center);
        if (canonical == null) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, TimesheetSyncErrorCode.UNKNOWN_CENTER.code(), "Unknown center.");
        }
        String normalized = normalize(mode);
        CenterSource row = sources.findById(canonical).orElse(null);
        if (row == null) {
            return sources.save(CenterSource.create(canonical, normalized));
        }
        if (normalized.equals(row.getSourceMode())) {
            row.clearPending();
        } else {
            row.markPending(normalized);
        }
        return sources.save(row);
    }

    private static String normalize(String mode) {
        String normalized = mode == null ? "" : mode.trim().toUpperCase(Locale.ROOT);
        if (!CenterSource.TIMESHEET.equals(normalized) && !CenterSource.MYHR_SKPI.equals(normalized)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    TimesheetSyncErrorCode.INVALID_HEADER.code(),
                    "Source mode must be TIMESHEET or MYHR_SKPI.");
        }
        return normalized;
    }
}
