package com.cmacgm.gbs.rst.api.domainhead.application;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.domainhead.domain.CenterDomainHeadAssignee;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadAssigneeRepository;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgReportedDomainHead;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgReportedDomainHeadRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgSeatRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rewrites Domain Head seats on the Center's active snapshot as the union of
 * the Daily file and Center Role.
 *
 * <p>A person keeps the seat while the current Daily snapshot still names that
 * person and position, or while Center Role still selects a position that
 * person occupies. The same person on the same position is one seat. MyHR has
 * no file side. Login reads this seat. Which Domain the person approves still
 * comes only from Center Role.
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
    private final OrgReportedDomainHeadRepository reported;
    private final LthSeatSync lthSeats;

    /**
     * @param assignees Center Role candidates
     * @param workforce occupants of a configured position
     * @param centerSources Timesheet or MyHR
     * @param snapshots active snapshot
     * @param seats occupancies
     * @param positions position nodes the seats attach to
     * @param reported Domain Head rows named by the Daily file
     * @param lthSeats Local Transformation Head seat for the same snapshot
     */
    public DomainHeadSeatSync(
            CenterDomainHeadAssigneeRepository assignees,
            WorkforceRead workforce,
            CenterSourceService centerSources,
            SourceSnapshotRepository snapshots,
            OrgSeatRepository seats,
            OrgPositionRepository positions,
            OrgReportedDomainHeadRepository reported,
            LthSeatSync lthSeats) {
        this.assignees = assignees;
        this.workforce = workforce;
        this.centerSources = centerSources;
        this.snapshots = snapshots;
        this.seats = seats;
        this.positions = positions;
        this.reported = reported;
        this.lthSeats = lthSeats;
    }

    /**
     * Rewrites Domain Head seats for every MyHR center onto the active MyHR snapshot.
     */
    @Transactional
    public void syncMyHrCenters() {
        syncMyHrCenters(null);
    }

    /**
     * Rewrites Domain Head seats for the selected MyHR centers. A null set
     * rewrites every center currently on MyHR + SKPI.
     *
     * @param only centers to rewrite, or null for every MyHR center
     */
    @Transactional
    public void syncMyHrCenters(Set<String> only) {
        for (String center : centerSources.centersWith(CenterSource.MYHR_SKPI)) {
            if (only != null && !only.contains(center)) {
                continue;
            }
            syncCenter(center);
        }
    }

    /**
     * Records the Daily file's Domain Head seats, then merges Center Role.
     * Call this only when the snapshot's Domain Head seats are still the file
     * rows and have not yet been merged. Does nothing when that snapshot does
     * not exist yet.
     *
     * @param center GBS center
     */
    @Transactional
    public void syncFromDaily(String center) {
        SnapshotTarget target = target(center);
        if (target == null || target.myHr()) {
            if (target != null) {
                writeMerged(target);
            }
            return;
        }
        mergeDaily(target.center(), target.snapshotId());
    }

    /**
     * Merges Center Role onto a Daily snapshot that was just activated, including
     * a center whose source mode is still the previous one.
     *
     * @param center GBS center
     * @param snapshotId ACTIVE Daily snapshot
     */
    @Transactional
    public void syncFromDaily(String center, UUID snapshotId) {
        if (center == null || center.isBlank() || snapshotId == null) {
            return;
        }
        mergeDaily(center.trim(), snapshotId);
    }

    private void mergeDaily(String center, UUID snapshotId) {
        reported.deleteStaleForCenter("DAILY", center, snapshotId);
        replaceReported(snapshotId, seats.findDomainHeadBySnapshot(snapshotId));
        writeMerged(new SnapshotTarget(center, snapshotId, false));
    }

    /**
     * Merges the already recorded Daily file with the current Center Role
     * configuration. Does not reread merged seats as if they were the file.
     * Does nothing when the snapshot does not exist yet.
     *
     * @param center GBS center
     */
    @Transactional
    public void syncCenter(String center) {
        SnapshotTarget target = target(center);
        if (target == null) {
            return;
        }
        writeMerged(target);
    }

    /**
     * Rebuilds the seats of a Center that has just changed source. A Daily snapshot
     * activated before the switch was merged with MyHR occupants, and a Domain Head seat
     * counts as occupancy, so those seats go back to the file rows before Center Role is
     * merged again. Does nothing when the snapshot does not exist yet.
     *
     * @param center GBS center
     */
    @Transactional
    public void rebuildAfterSwitch(String center) {
        SnapshotTarget target = target(center);
        if (target == null) {
            return;
        }
        if (!target.myHr()) {
            seats.deleteDomainHeadSeats(target.snapshotId());
            Map<String, Set<String>> file = new LinkedHashMap<>();
            for (OrgReportedDomainHead row : reported.findBySnapshotId(target.snapshotId())) {
                add(file, row.getPositionId(), row.getCcgid());
            }
            saveSeats(target, file);
        }
        writeMerged(target);
    }

    private void replaceReported(UUID snapshotId, List<OrgSeat> fileSeats) {
        Map<String, Set<String>> file = new LinkedHashMap<>();
        for (OrgSeat seat : fileSeats) {
            add(file, seat.getPositionId(), seat.getCcgid());
        }
        reported.deleteBySnapshotId(snapshotId);
        for (Map.Entry<String, Set<String>> entry : file.entrySet()) {
            for (String ccgid : entry.getValue()) {
                reported.save(OrgReportedDomainHead.create(snapshotId, ccgid, entry.getKey()));
            }
        }
    }

    private void writeMerged(SnapshotTarget target) {
        Map<String, Set<String>> desired = new LinkedHashMap<>();
        if (!target.myHr()) {
            for (OrgReportedDomainHead row : reported.findBySnapshotId(target.snapshotId())) {
                add(desired, row.getPositionId(), row.getCcgid());
            }
        }
        for (CenterDomainHeadAssignee row : assignees.findByKeyCenterOrderBySortOrderAsc(target.center())) {
            String positionId = row.getPositionId() == null ? "" : row.getPositionId().trim();
            if (positionId.isEmpty()) {
                continue;
            }
            for (String ccgid : workforce.boundCcgids(target.center(), positionId)) {
                add(desired, positionId, ccgid);
            }
        }
        if (target.myHr()) {
            seats.deleteDomainHeadSeatsForCenter(target.snapshotId(), target.center());
        } else {
            seats.deleteDomainHeadSeats(target.snapshotId());
        }
        saveSeats(target, desired);
        lthSeats.syncCenter(target.center());
    }

    private void saveSeats(SnapshotTarget target, Map<String, Set<String>> desired) {
        for (Map.Entry<String, Set<String>> entry : desired.entrySet()) {
            ensurePosition(target.snapshotId(), entry.getKey(), target.center());
        }
        // Seat rows reference the position node. Flush the new node before the seat insert.
        positions.flush();
        for (Map.Entry<String, Set<String>> entry : desired.entrySet()) {
            for (String ccgid : entry.getValue()) {
                seats.save(OrgSeat.create(target.snapshotId(), ccgid, entry.getKey(), ROLE));
            }
        }
    }

    private void add(Map<String, Set<String>> desired, String positionId, String ccgid) {
        String position = positionId == null ? "" : positionId.trim();
        String id = ccgid == null ? "" : ccgid.trim().toUpperCase(Locale.ROOT);
        if (position.isEmpty() || id.isEmpty()) {
            return;
        }
        desired.computeIfAbsent(position, ignored -> new LinkedHashSet<>()).add(id);
    }

    private void ensurePosition(UUID snapshotId, String positionId, String center) {
        OrgPosition.Id id = new OrgPosition.Id(snapshotId, positionId, ROLE);
        if (positions.findById(id).isEmpty()) {
            positions.save(OrgPosition.create(snapshotId, positionId, ROLE, center));
        }
    }

    private SnapshotTarget target(String center) {
        if (center == null || center.isBlank()) {
            return null;
        }
        String trimmed = center.trim();
        boolean myHr = CenterSource.MYHR_SKPI.equals(centerSources.sourceMode(trimmed));
        Optional<SourceSnapshot> snapshot = myHr
                ? snapshots.findByKindAndStatusAndCenter("MYHR", "ACTIVE", "")
                : snapshots.findByKindAndStatusAndCenter("DAILY", "ACTIVE", trimmed);
        if (snapshot.isEmpty()) {
            return null;
        }
        return new SnapshotTarget(trimmed, snapshot.get().getId(), myHr);
    }

    private record SnapshotTarget(String center, UUID snapshotId, boolean myHr) {
    }
}
