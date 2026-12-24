package com.cmacgm.gbs.rst.api.domainhead.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.domainhead.domain.CenterLth;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterLthRepository;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgSeatRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rewrites the one Local Transformation Head seat for a Center from Center Roles.
 * Login does not change this configuration. A save or a snapshot activation does.
 */
@Service
public class LthSeatSync {

    private static final String ROLE = RstRoles.LOCAL_TRANSFORMATION_HEAD;

    private final CenterLthRepository lthRows;
    private final WorkforceRead workforce;
    private final CenterSourceService centerSources;
    private final SourceSnapshotRepository snapshots;
    private final OrgSeatRepository seats;
    private final OrgPositionRepository positions;

    /**
     * @param lthRows one position per Center
     * @param workforce occupants of the configured position
     * @param centerSources Timesheet or MyHR
     * @param snapshots active snapshot
     * @param seats occupancies
     * @param positions position node the seat attaches to
     */
    public LthSeatSync(
            CenterLthRepository lthRows,
            WorkforceRead workforce,
            CenterSourceService centerSources,
            SourceSnapshotRepository snapshots,
            OrgSeatRepository seats,
            OrgPositionRepository positions) {
        this.lthRows = lthRows;
        this.workforce = workforce;
        this.centerSources = centerSources;
        this.snapshots = snapshots;
        this.seats = seats;
        this.positions = positions;
    }

    /**
     * Replaces this Center's Local Transformation Head seats with the people who
     * currently hold the configured position. A cleared configuration removes the seats.
     * Does nothing when the snapshot does not exist yet.
     *
     * @param center GBS center
     */
    @Transactional
    public void syncCenter(String center) {
        if (center == null || center.isBlank()) {
            return;
        }
        String trimmed = center.trim();
        Optional<SourceSnapshot> snapshot = activeSnapshot(trimmed);
        if (snapshot.isEmpty()) {
            return;
        }
        UUID snapshotId = snapshot.get().getId();
        String positionId = configuredPosition(trimmed);
        seats.deleteLthSeatsForCenter(snapshotId, trimmed, positionId);
        if (positionId.isEmpty()) {
            return;
        }
        List<String> occupants = workforce.boundCcgids(trimmed, positionId);
        if (occupants.isEmpty()) {
            return;
        }
        ensurePosition(snapshotId, positionId, trimmed);
        positions.flush();
        for (String ccgid : occupants) {
            seats.save(OrgSeat.create(snapshotId, ccgid, positionId, ROLE));
        }
    }

    private String configuredPosition(String center) {
        CenterLth row = lthRows.findById(center).orElse(null);
        if (row == null || row.getPositionId() == null || row.getPositionId().isBlank()) {
            return "";
        }
        return row.getPositionId().trim();
    }

    private void ensurePosition(UUID snapshotId, String positionId, String center) {
        OrgPosition.Id id = new OrgPosition.Id(snapshotId, positionId, ROLE);
        if (positions.findById(id).isEmpty()) {
            positions.save(OrgPosition.create(snapshotId, positionId, ROLE, center));
        }
    }

    private Optional<SourceSnapshot> activeSnapshot(String center) {
        if (CenterSource.MYHR_SKPI.equals(centerSources.sourceMode(center))) {
            return snapshots.findByKindAndStatusAndCenter("MYHR", "ACTIVE", "");
        }
        return snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", center);
    }
}
