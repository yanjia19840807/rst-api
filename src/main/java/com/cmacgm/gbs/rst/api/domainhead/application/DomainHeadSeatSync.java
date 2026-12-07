package com.cmacgm.gbs.rst.api.domainhead.application;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.domainhead.domain.CenterDomainHeadAssignee;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadAssigneeRepository;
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
 * Writes Domain Head occupancies from Center Role onto the Center's active snapshot.
 * The Daily file does not create these seats. One seat is one person on one configured
 * position, even when several domains share that position.
 */
@Service
public class DomainHeadSeatSync {

    private static final String ROLE = "DOMAIN_HEAD";

    private final CenterDomainHeadAssigneeRepository assignees;
    private final WorkforceRead workforce;
    private final CenterSourceService centerSources;
    private final SourceSnapshotRepository snapshots;
    private final OrgSeatRepository seats;
    private final OrgPositionRepository positions;

    /**
     * @param assignees Center Role candidates
     * @param workforce occupants of a configured position
     * @param centerSources Timesheet or MyHR
     * @param snapshots active snapshot
     * @param seats occupancies
     * @param positions position nodes the seats attach to
     */
    public DomainHeadSeatSync(
            CenterDomainHeadAssigneeRepository assignees,
            WorkforceRead workforce,
            CenterSourceService centerSources,
            SourceSnapshotRepository snapshots,
            OrgSeatRepository seats,
            OrgPositionRepository positions) {
        this.assignees = assignees;
        this.workforce = workforce;
        this.centerSources = centerSources;
        this.snapshots = snapshots;
        this.seats = seats;
        this.positions = positions;
    }

    /**
     * Rewrites Domain Head seats for every MyHR center onto the active MyHR snapshot.
     */
    @Transactional
    public void syncMyHrCenters() {
        for (String center : centerSources.centersWith(CenterSource.MYHR_SKPI)) {
            syncCenter(center);
        }
    }

    /**
     * Replaces this Center's Domain Head seats on its active snapshot with the live
     * Center Role configuration. Does nothing when that snapshot does not exist yet.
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
        seats.deleteDomainHeadSeatsForCenter(snapshotId, trimmed);
        Map<String, Set<String>> desired = desiredSeats(trimmed);
        for (Map.Entry<String, Set<String>> entry : desired.entrySet()) {
            ensurePosition(snapshotId, entry.getKey());
            for (String ccgid : entry.getValue()) {
                seats.save(OrgSeat.create(snapshotId, ccgid, entry.getKey(), ROLE));
            }
        }
    }

    private Map<String, Set<String>> desiredSeats(String center) {
        Map<String, Set<String>> desired = new LinkedHashMap<>();
        for (CenterDomainHeadAssignee row : assignees.findByKeyCenterOrderBySortOrderAsc(center)) {
            String positionId = row.getPositionId() == null ? "" : row.getPositionId().trim();
            if (positionId.isEmpty()) {
                continue;
            }
            for (String ccgid : workforce.boundCcgids(center, positionId)) {
                desired.computeIfAbsent(positionId, ignored -> new LinkedHashSet<>()).add(ccgid);
            }
        }
        return desired;
    }

    private void ensurePosition(UUID snapshotId, String positionId) {
        OrgPosition.Id id = new OrgPosition.Id(snapshotId, positionId, ROLE);
        if (positions.findById(id).isEmpty()) {
            positions.save(OrgPosition.create(snapshotId, positionId, ROLE));
        }
    }

    private Optional<SourceSnapshot> activeSnapshot(String center) {
        if (CenterSource.MYHR_SKPI.equals(centerSources.sourceMode(center))) {
            return snapshots.findByKindAndStatusAndCenter("MYHR", "ACTIVE", "");
        }
        return snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", center);
    }
}
