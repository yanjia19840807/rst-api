package com.cmacgm.gbs.rst.api.domainhead.application;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the one Local Transformation Head seat for a Center when that person logs in.
 * The position is the single Center Role position. A later login replaces the previous row.
 */
@Service
public class LthSeatSync {

    private static final String ROLE = RstRoles.LOCAL_TRANSFORMATION_HEAD;

    private final DomainHeadConfigService domainHeads;
    private final CenterLthRepository lthRows;
    private final CenterSourceService centerSources;
    private final SourceSnapshotRepository snapshots;
    private final OrgSeatRepository seats;
    private final OrgPositionRepository positions;

    /**
     * @param domainHeads Center Role match for the signing-in person
     * @param lthRows one position per Center
     * @param centerSources Timesheet or MyHR
     * @param snapshots active snapshot
     * @param seats occupancies
     * @param positions position node the seat attaches to
     */
    public LthSeatSync(
            DomainHeadConfigService domainHeads,
            CenterLthRepository lthRows,
            CenterSourceService centerSources,
            SourceSnapshotRepository snapshots,
            OrgSeatRepository seats,
            OrgPositionRepository positions) {
        this.domainHeads = domainHeads;
        this.lthRows = lthRows;
        this.centerSources = centerSources;
        this.snapshots = snapshots;
        this.seats = seats;
        this.positions = positions;
    }

    /**
     * Replaces each Center's Local Transformation Head seat when this person is that
     * Center's configured LTH. Does nothing for anyone else, or when the snapshot
     * does not exist yet.
     *
     * @param ccgid signing-in person
     */
    @Transactional
    public void syncOnLogin(String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            return;
        }
        String id = ccgid.trim().toUpperCase(Locale.ROOT);
        Set<String> keys = domainHeads.assignedLthKeysFor(id);
        if (keys.isEmpty()) {
            return;
        }
        for (CenterLth row : lthRows.findAll()) {
            String positionId = row.getPositionId() == null ? "" : row.getPositionId().trim();
            if (positionId.isEmpty() || !keys.contains(positionId)) {
                continue;
            }
            replace(row.getCenter(), positionId, id);
        }
    }

    private void replace(String center, String positionId, String ccgid) {
        Optional<SourceSnapshot> snapshot = activeSnapshot(center);
        if (snapshot.isEmpty()) {
            return;
        }
        UUID snapshotId = snapshot.get().getId();
        List<OrgSeat> existing = seats.findLthSeatsForCenter(snapshotId, center, positionId);
        if (existing.size() == 1
                && ccgid.equalsIgnoreCase(existing.getFirst().getCcgid())
                && positionId.equals(existing.getFirst().getPositionId())) {
            return;
        }
        seats.deleteLthSeatsForCenter(snapshotId, center, positionId);
        ensurePosition(snapshotId, positionId);
        seats.save(OrgSeat.create(snapshotId, ccgid, positionId, ROLE));
    }

    private void ensurePosition(UUID snapshotId, String positionId) {
        OrgPosition.Id id = new OrgPosition.Id(snapshotId, positionId, ROLE);
        if (positions.findById(id).isEmpty()) {
            positions.save(OrgPosition.create(snapshotId, positionId, ROLE));
        }
    }

    private Optional<SourceSnapshot> activeSnapshot(String center) {
        if (center == null || center.isBlank()) {
            return Optional.empty();
        }
        String trimmed = center.trim();
        if (CenterSource.MYHR_SKPI.equals(centerSources.sourceMode(trimmed))) {
            return snapshots.findByKindAndStatusAndCenter("MYHR", "ACTIVE", "");
        }
        return snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", trimmed);
    }
}
