package com.cmacgm.gbs.rst.api.sourcedata.application;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterDeliveryHc;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPositionParent;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.ProcessScope;

/**
 * Copies centers that this sync did not replace onto the new global snapshot.
 */
final class SourceSnapshotCarry {

    private SourceSnapshotCarry() {
    }

    /**
     * Appends people, seats, positions, and parent edges whose center was not replaced.
     * A position node already written for a replaced center is left as the new copy.
     *
     * @param snapshotId new snapshot
     * @param replacedCenters centers written from the file
     * @param previousPeople people on the previous snapshot
     * @param previousSeats seats on the previous snapshot
     * @param previousPositions position nodes on the previous snapshot
     * @param previousEdges parent edges on the previous snapshot
     * @param people combined people, already containing the replaced centers
     * @param seats combined seats
     * @param positions combined position nodes
     * @param edges combined parent edges
     */
    static void addKeptOrg(
            UUID snapshotId,
            Set<String> replacedCenters,
            Set<String> keepCenters,
            List<OrgPerson> previousPeople,
            List<OrgSeat> previousSeats,
            List<OrgPosition> previousPositions,
            List<OrgPositionParent> previousEdges,
            List<OrgPerson> people,
            List<OrgSeat> seats,
            List<OrgPosition> positions,
            List<OrgPositionParent> edges) {
        Set<String> replaced = replacedCenters == null ? Set.of() : replacedCenters;
        Set<String> freshPeople = new LinkedHashSet<>();
        for (OrgPerson person : people) {
            freshPeople.add(person.getCcgid());
        }
        List<OrgPerson> keptPeople = new ArrayList<>();
        Set<String> keptCcgids = new LinkedHashSet<>();
        for (OrgPerson person : previousPeople) {
            if (freshPeople.contains(person.getCcgid())) {
                continue;
            }
            if (person.getCenter() != null && replaced.contains(person.getCenter())) {
                continue;
            }
            if (person.getCenter() != null && keepCenters != null && !keepCenters.contains(person.getCenter())) {
                continue;
            }
            keptPeople.add(person);
            keptCcgids.add(person.getCcgid());
        }
        Set<String> positionIds = new LinkedHashSet<>();
        List<OrgSeat> keptSeats = new ArrayList<>();
        for (OrgSeat seat : previousSeats) {
            if (!keptCcgids.contains(seat.getCcgid())) {
                continue;
            }
            keptSeats.add(seat);
            if (seat.getPositionId() != null) {
                positionIds.add(seat.getPositionId());
            }
        }
        boolean grew = true;
        while (grew) {
            grew = false;
            for (OrgPositionParent edge : previousEdges) {
                if (positionIds.contains(edge.getPositionId())
                        && edge.getParentPositionId() != null
                        && positionIds.add(edge.getParentPositionId())) {
                    grew = true;
                }
            }
        }
        Set<String> freshPositions = new LinkedHashSet<>();
        for (OrgPosition position : positions) {
            freshPositions.add(key(position.getPositionId(), position.getRoleType()));
        }
        Set<String> freshEdges = new LinkedHashSet<>();
        for (OrgPositionParent edge : edges) {
            freshEdges.add(edgeKey(edge));
        }
        for (OrgPerson person : keptPeople) {
            people.add(OrgPerson.create(
                    snapshotId,
                    person.getCcgid(),
                    person.getEmpId(),
                    person.getCenter(),
                    person.getName(),
                    person.getEmail(),
                    person.getJobRole()));
        }
        for (OrgSeat seat : keptSeats) {
            seats.add(OrgSeat.create(snapshotId, seat.getCcgid(), seat.getPositionId(), seat.getRoleType()));
        }
        for (OrgPosition position : previousPositions) {
            if (!positionIds.contains(position.getPositionId())) {
                continue;
            }
            if (position.getCenter() != null
                    && !position.getCenter().isBlank()
                    && keepCenters != null
                    && !keepCenters.contains(position.getCenter())) {
                continue;
            }
            if (!freshPositions.add(key(position.getPositionId(), position.getRoleType()))) {
                continue;
            }
            positions.add(OrgPosition.create(
                    snapshotId, position.getPositionId(), position.getRoleType(), position.getCenter()));
        }
        for (OrgPositionParent edge : previousEdges) {
            if (!positionIds.contains(edge.getPositionId())) {
                continue;
            }
            if (!freshEdges.add(edgeKey(edge))) {
                continue;
            }
            edges.add(OrgPositionParent.create(
                    snapshotId,
                    edge.getPositionId(),
                    edge.getRoleType(),
                    edge.getParentPositionId(),
                    edge.getParentRoleType()));
        }
    }

    /**
     * Appends process and Delivery HC rows whose center was not replaced.
     *
     * @param snapshotId new snapshot
     * @param replacedCenters centers written from the file
     * @param previousProcesses processes on the previous snapshot
     * @param previousLines Delivery HC on the previous snapshot
     * @param processes combined processes, already containing the replaced centers
     * @param lines combined Delivery HC
     */
    static void addKeptKpi(
            UUID snapshotId,
            Set<String> replacedCenters,
            Set<String> keepCenters,
            List<ProcessScope> previousProcesses,
            List<CenterDeliveryHc> previousLines,
            List<ProcessScope> processes,
            List<CenterDeliveryHc> lines) {
        Set<String> replaced = replacedCenters == null ? Set.of() : replacedCenters;
        Set<String> freshProcesses = new LinkedHashSet<>();
        for (ProcessScope row : processes) {
            freshProcesses.add(key(row.getCenter(), row.getPl3Code()));
        }
        Set<String> freshLines = new LinkedHashSet<>();
        for (CenterDeliveryHc row : lines) {
            freshLines.add(lineKey(row));
        }
        for (ProcessScope row : previousProcesses) {
            if (row.getCenter() != null && replaced.contains(row.getCenter())) {
                continue;
            }
            if (row.getCenter() != null && keepCenters != null && !keepCenters.contains(row.getCenter())) {
                continue;
            }
            if (!freshProcesses.add(key(row.getCenter(), row.getPl3Code()))) {
                continue;
            }
            processes.add(ProcessScope.create(
                    snapshotId,
                    row.getCenter(),
                    row.getPl3Code(),
                    row.getPl3Name(),
                    row.getDomain(),
                    row.getPl1(),
                    row.getPl2()));
        }
        for (CenterDeliveryHc row : previousLines) {
            if (row.getCenter() != null && replaced.contains(row.getCenter())) {
                continue;
            }
            if (row.getCenter() != null && keepCenters != null && !keepCenters.contains(row.getCenter())) {
                continue;
            }
            if (!freshLines.add(lineKey(row))) {
                continue;
            }
            lines.add(CenterDeliveryHc.create(
                    snapshotId,
                    row.getCenter(),
                    row.getPl3Code(),
                    row.getCarrier(),
                    row.getSite(),
                    row.getCustomerCountry(),
                    row.getHc()));
        }
    }

    private static String key(String left, String right) {
        return left + "\0" + right;
    }

    private static String edgeKey(OrgPositionParent edge) {
        return edge.getPositionId() + "\0" + edge.getRoleType() + "\0"
                + edge.getParentPositionId() + "\0" + edge.getParentRoleType();
    }

    private static String lineKey(CenterDeliveryHc row) {
        return row.getCenter() + "\0" + row.getPl3Code() + "\0" + row.getCarrier() + "\0"
                + row.getSite() + "\0" + row.getCustomerCountry();
    }
}
