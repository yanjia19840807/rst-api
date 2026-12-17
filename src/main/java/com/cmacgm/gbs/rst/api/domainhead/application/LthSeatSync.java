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
 * Keeps one Local Transformation Head for a Center.
 * A sign-in whose SSO roles include LTH points that Center at the signing-in person
 * and rewrites the single seat. Any other sign-in only refreshes the seat when this
 * person is already the configured LTH.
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
     * Refreshes the seat when this person is already the configured LTH.
     *
     * @param ccgid signing-in person
     */
    @Transactional
    public void syncOnLogin(String ccgid) {
        sync(ccgid, false);
    }

    /**
     * When {@code ssoLth} is true, this person's Center LTH becomes their own position,
     * then the single seat is rewritten. Otherwise this only refreshes an existing assignment.
     *
     * @param ccgid signing-in person
     * @param ssoLth token or dev header carried the SSO name {@code LTH}
     */
    @Transactional
    public void syncOnLogin(String ccgid, boolean ssoLth) {
        sync(ccgid, ssoLth);
    }

    private void sync(String ccgid, boolean ssoLth) {
        if (ccgid == null || ccgid.isBlank()) {
            return;
        }
        String id = ccgid.trim().toUpperCase(Locale.ROOT);
        if (ssoLth) {
            Optional<DomainHeadConfigService.ClaimedLth> claimed = domainHeads.claimLthForLogin(id);
            if (claimed.isEmpty()) {
                return;
            }
            replace(claimed.get().center(), claimed.get().positionId(), id);
            return;
        }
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
