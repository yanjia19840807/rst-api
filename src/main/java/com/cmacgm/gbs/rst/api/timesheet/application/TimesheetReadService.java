package com.cmacgm.gbs.rst.api.timesheet.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.security.RstCenters;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.workforce.OrgRoleSet;
import com.cmacgm.gbs.rst.api.timesheet.domain.SupervisorDeliveryHc;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPosition;
import com.cmacgm.gbs.rst.api.timesheet.domain.MonthlyScope;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SupervisorDeliveryHcRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgSeatRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPersonRepository;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPositionParent;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionParentRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.OrgPositionRepository;
import com.cmacgm.gbs.rst.api.timesheet.persistence.MonthlyScopeRepository;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read model over ACTIVE Daily org and Monthly scope / KPI snapshots.
 */
@Service
public class TimesheetReadService {

    private final SourceSnapshotRepository syncRuns;
    private final OrgPersonRepository people;
    private final OrgSeatRepository seats;
    private final OrgPositionRepository positions;
    private final OrgPositionParentRepository parents;
    private final MonthlyScopeRepository scopes;
    private final SupervisorDeliveryHcRepository kpis;
    private final CenterSourceService centerSources;

    /**
     * @param syncRuns run headers
     * @param people Daily people
     * @param seats Daily occupancies
     * @param positions Daily positions
     * @param parents Daily parent edges
     * @param scopes Monthly scopes
     * @param kpis Monthly KPIs
     * @param centerSources Center source mode, used to ignore residual Daily
     */
    public TimesheetReadService(
            SourceSnapshotRepository syncRuns,
            OrgPersonRepository people,
            OrgSeatRepository seats,
            OrgPositionRepository positions,
            OrgPositionParentRepository parents,
            MonthlyScopeRepository scopes,
            SupervisorDeliveryHcRepository kpis,
            CenterSourceService centerSources) {
        this.syncRuns = syncRuns;
        this.people = people;
        this.seats = seats;
        this.positions = positions;
        this.parents = parents;
        this.scopes = scopes;
        this.kpis = kpis;
        this.centerSources = centerSources;
    }

    /**
     * @return ACTIVE Daily and Monthly headers, one per Center
     */
    @Transactional(readOnly = true)
    public ActiveSnapshots activeSnapshots() {
        return new ActiveSnapshots(findActive("DAILY"), findActive("MONTHLY"));
    }

    /**
     * Requires an ACTIVE Daily snapshot for the Center.
     *
     * @param center GBS center
     * @return Daily header
     */
    @Transactional(readOnly = true)
    public ActiveSnapshot activeDaily(String center) {
        return requireActive("DAILY", center);
    }

    /**
     * Requires an ACTIVE Monthly snapshot for the Center.
     *
     * @param center GBS center
     * @return Monthly header
     */
    @Transactional(readOnly = true)
    public ActiveSnapshot activeMonthly(String center) {
        return requireActive("MONTHLY", center);
    }

    private ActiveSnapshot requireActive(String kind, String center) {
        return findActive(kind, center)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.CONFLICT,
                        "DAILY".equals(kind) ? "active-timesheet-org-missing" : "active-timesheet-kpi-missing",
                        "No ACTIVE " + kind + " Timesheet snapshot is available"
                                + (center == null || center.isBlank() ? "." : " for " + center + ".")));
    }

    private Optional<ActiveSnapshot> findActive(String kind, String center) {
        if (center == null || center.isBlank()) {
            return Optional.empty();
        }
        return syncRuns.findByKindAndStatusAndCenter(kind, "ACTIVE", center.trim()).map(this::toSnapshot);
    }

    private List<ActiveSnapshot> findActive(String kind) {
        return syncRuns.findByKindAndStatus(kind, "ACTIVE").stream()
                .map(this::toSnapshot)
                .toList();
    }

    private ActiveSnapshot toSnapshot(SourceSnapshot run) {
        return new ActiveSnapshot(
                run.getId(),
                run.getKind(),
                run.getCenter(),
                run.getSyncDate(),
                run.getRowCount() == null ? 0 : run.getRowCount());
    }

    /**
     * Monthly scopes owned by a Supervisor position, whether or not it has an occupant.
     *
     * @param supervisorPositionId position
     * @return scopes
     */
    @Transactional(readOnly = true)
    public List<HierarchyCandidate> hierarchyForPosition(String supervisorPositionId) {
        if (supervisorPositionId == null || supervisorPositionId.isBlank()) {
            return List.of();
        }
        return scopes.findActiveBySupervisorPositionIdIn(List.of(supervisorPositionId.trim())).stream()
                .map(scope -> new HierarchyCandidate(
                        scope.getSupervisorPositionId(),
                        scope.getCenter(),
                        scope.getDomain(),
                        scope.getPl1(),
                        scope.getPl2(),
                        scope.getPl3Code(),
                        scope.getPl3Name()))
                .toList();
    }

    /**
     * Whether this Supervisor position still owns the PL3.
     *
     * @param positionId supervisor position
     * @param pl3Code PL3
     * @param center GBS center
     * @return true when the scope exists
     */
    @Transactional(readOnly = true)
    public boolean positionHasScope(String positionId, String pl3Code, String center) {
        if (positionId == null || pl3Code == null || center == null || center.isBlank()) {
            return false;
        }
        return scopes.existsActiveScope(positionId.trim(), pl3Code, center.trim());
    }

    /**
     * Occupied Daily Agents who report to this Supervisor position.
     *
     * @param supervisorPositionId supervisor position
     * @param center GBS center
     * @return agents
     */
    @Transactional(readOnly = true)
    public List<com.cmacgm.gbs.rst.api.workforce.ScopeAgent> agentsReportingTo(
            String supervisorPositionId, String center) {
        if (supervisorPositionId == null || supervisorPositionId.isBlank()
                || center == null || center.isBlank()) {
            return List.of();
        }
        return people.findActiveAgentsReportingTo(supervisorPositionId.trim(), center.trim());
    }

    /**
     * Toolkit hierarchy for a Supervisor occupant.
     *
     * @param supervisorCcgid supervisor
     * @return scopes
     */
    @Transactional(readOnly = true)
    public List<HierarchyCandidate> supervisorHierarchy(String supervisorCcgid) {
        return scopes.findActiveBySupervisorCcgid(supervisorCcgid).stream()
                .map(scope -> new HierarchyCandidate(
                        scope.getSupervisorPositionId(),
                        scope.getCenter(),
                        scope.getDomain(),
                        scope.getPl1(),
                        scope.getPl2(),
                        scope.getPl3Code(),
                        scope.getPl3Name()))
                .toList();
    }

    /**
     * Shared KPI countries from Monthly.
     *
     * @param center GBS center
     * @param supervisorPositionId supervisor position
     * @param pl3Code PL3
     * @return countries
     */
    @Transactional(readOnly = true)
    public List<String> countries(String center, String supervisorPositionId, String pl3Code) {
        if (center == null || center.isBlank()) {
            return List.of();
        }
        return kpis.findActiveCountries(supervisorPositionId, pl3Code, center.trim());
    }

    /**
     * Structural alignment of persisted KPI keys against ACTIVE Monthly.
     *
     * @param center GBS center
     * @param supervisorPositionId supervisor position
     * @param pl3Code PL3
     * @param keys persisted or frozen keys
     * @return alignment; missing Monthly is treated as out of scope
     */
    @Transactional(readOnly = true)
    public TimesheetAlignment align(
            String center, String supervisorPositionId, String pl3Code, List<TimesheetAlignment.Key> keys) {
        boolean monthlyPresent = findActive("MONTHLY", center).isPresent();
        boolean scopePresent = monthlyPresent
                && supervisorPositionId != null
                && pl3Code != null
                && scopes.existsActiveScope(supervisorPositionId, pl3Code, center.trim());
        LocalDate syncDate = findActiveMonthlySyncDate(center, supervisorPositionId, pl3Code);
        Map<TimesheetAlignment.Key, BigDecimal> current = new LinkedHashMap<>();
        if (scopePresent) {
            for (var row : kpis.findActiveKpis(supervisorPositionId, pl3Code, center.trim())) {
                TimesheetAlignment.Key key = new TimesheetAlignment.Key(
                        row.getCarrier(), row.getSite(), row.getCustomerCountry());
                current.merge(key, row.getHc() == null ? BigDecimal.ZERO : row.getHc(), BigDecimal::add);
            }
        }
        return TimesheetAlignment.evaluate(scopePresent, syncDate, keys == null ? List.of() : keys, current);
    }

    /**
     * Shared KPI rows from Monthly.
     *
     * @param center GBS center
     * @param supervisorPositionId supervisor position
     * @param pl3Code PL3
     * @param countries selected countries
     * @return KPI candidates
     */
    @Transactional(readOnly = true)
    public List<KpiCandidate> kpis(
            String center, String supervisorPositionId, String pl3Code, List<String> countries) {
        if (center == null || center.isBlank() || countries == null || countries.isEmpty()) {
            return List.of();
        }
        return kpis.findActiveKpis(supervisorPositionId, pl3Code, countries, center.trim()).stream()
                .map(row -> new KpiCandidate(
                        row.getCarrier(), row.getSite(), row.getCustomerCountry(), row.getHc()))
                .toList();
    }

    /**
     * @param ccgid supervisor
     * @param supervisorPositionId position
     * @param pl3Code PL3
     * @param center GBS center
     * @return true when Monthly scope is owned
     */
    @Transactional(readOnly = true)
    public boolean supervisorOwnsScope(
            String ccgid, String supervisorPositionId, String pl3Code, String center) {
        if (center == null || center.isBlank()) {
            return false;
        }
        return scopes.existsActiveForSupervisor(ccgid, supervisorPositionId, pl3Code, center.trim());
    }

    /**
     * @param ccgid agent
     * @param supervisorPositionId toolkit supervisor position
     * @param pl3Code toolkit PL3
     * @param center GBS center
     * @return true when the Daily seat reports to this Supervisor and Monthly
     *     scope owns the PL3
     */
    @Transactional(readOnly = true)
    public boolean agentCanUse(
            String ccgid, String supervisorPositionId, String pl3Code, String center) {
        if (center == null || center.isBlank()) {
            return false;
        }
        return scopes.existsActiveForAgent(ccgid, supervisorPositionId, pl3Code, center.trim());
    }

    /**
     * @param agentPositionId covered AGENT position
     * @param supervisorPositionId toolkit supervisor position
     * @param pl3Code toolkit PL3
     * @param center GBS center
     * @return true when that position can use the Toolkit
     */
    @Transactional(readOnly = true)
    public boolean agentPositionCanUse(
            String agentPositionId, String supervisorPositionId, String pl3Code, String center) {
        if (agentPositionId == null || agentPositionId.isBlank() || center == null || center.isBlank()) {
            return false;
        }
        return scopes.existsActiveForAgentPosition(
                agentPositionId.trim(), supervisorPositionId, pl3Code, center.trim());
    }

    /**
     * Distinct team agents under a Supervisor.
     *
     * @param supervisorCcgid supervisor
     * @return agents
     */
    @Transactional(readOnly = true)
    public List<TeamAgent> teamAgents(String supervisorCcgid) {
        LinkedHashMap<String, TeamAgent> unique = new LinkedHashMap<>();
        for (OrgPerson person : people.findActiveReportsBySupervisorCcgid(supervisorCcgid)) {
            unique.computeIfAbsent(
                    person.getCcgid(),
                    ccgid -> new TeamAgent(
                            ccgid,
                            person.getName() == null ? ccgid : person.getName(),
                            person.getEmail()));
        }
        return List.copyOf(unique.values());
    }

    /**
     * Display name from ACTIVE Daily person, else the ccgid.
     *
     * @param ccgid identity
     * @return name
     */
    @Transactional(readOnly = true)
    public String displayNameByCcgid(String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            return null;
        }
        String trimmed = ccgid.trim();
        return findDisplayName(trimmed).orElse(trimmed);
    }

    /**
     * Display name from ACTIVE Daily person when the identity exists.
     *
     * @param ccgid identity
     * @return name when present
     */
    @Transactional(readOnly = true)
    public Optional<String> findDisplayName(String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            return Optional.empty();
        }
        return people.findActiveNameByCcgid(ccgid.trim());
    }

    /**
     * GBS Center for an ACTIVE Daily identity. Uses the person row first, then
     * the occupied position when the person Center is blank.
     *
     * @param ccgid identity
     * @return center when present
     */
    @Transactional(readOnly = true)
    public Optional<String> findActiveCenter(String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            return Optional.empty();
        }
        return people.findActiveByCcgid(ccgid.trim()).flatMap(person -> {
            String fromPerson = trimToNull(person.getCenter());
            if (fromPerson != null) {
                return Optional.of(fromPerson);
            }
            return syncRuns.findById(person.getSyncRunId())
                    .map(SourceSnapshot::getCenter)
                    .map(this::trimToNull);
        });
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * Positions that sit on the ACTIVE Daily snapshot of a Timesheet center.
     * A MyHR center's Daily rows are not included.
     *
     * @param centers Timesheet centers
     * @param positionIds positions to test
     * @return matching position ids
     */
    @Transactional(readOnly = true)
    public Set<String> positionIdsInCenters(Collection<String> centers, Collection<String> positionIds) {
        List<String> ids = normalizeIds(positionIds);
        List<String> owned = centers == null
                ? List.of()
                : centers.stream().filter(center -> center != null && !center.isBlank()).distinct().toList();
        if (ids.isEmpty() || owned.isEmpty()) {
            return Set.of();
        }
        return new LinkedHashSet<>(positions.findActivePositionIdsInCenters(owned, ids));
    }

    /**
     * Positions present on an ACTIVE Daily snapshot.
     *
     * @param positionIds positions
     * @return Daily position ids
     */
    public Set<String> dailyPositionIds(Collection<String> positionIds) {
        List<String> ids = normalizeIds(positionIds);
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new LinkedHashSet<>(positions.findActiveDailyPositionIds(ids));
    }

    /**
     * Daily positions whose snapshot Center is not a current MyHR Center.
     *
     * @param positionIds positions
     * @param myHrCenters Centers that currently use MyHR
     * @return Timesheet-owned Daily position ids
     */
    public Set<String> dailyPositionIdsOutside(Collection<String> positionIds, Collection<String> myHrCenters) {
        List<String> ids = normalizeIds(positionIds);
        if (ids.isEmpty()) {
            return Set.of();
        }
        List<String> excluded = myHrCenters == null
                ? List.of()
                : myHrCenters.stream().filter(center -> center != null && !center.isBlank()).distinct().toList();
        if (excluded.isEmpty()) {
            return dailyPositionIds(ids);
        }
        return new LinkedHashSet<>(positions.findActiveDailyPositionIdsOutsideCenters(ids, excluded));
    }

    /**
     * Role types present on an ACTIVE Daily position.
     *
     * @param positionId position
     * @return roles, stable order
     */
    @Transactional(readOnly = true)
    public List<String> roleTypesOfPosition(String positionId) {
        if (positionId == null || positionId.isBlank()) {
            return List.of();
        }
        return OrgRoleSet.normalizeList(
                timesheetDailyPositions(positions.findActiveByPositionId(positionId.trim())).stream()
                        .map(OrgPosition::getRoleType)
                        .filter(role -> role != null && !role.isBlank())
                        .distinct()
                        .toList());
    }

    /**
     * Role types for many ACTIVE Daily positions. Positions with no node are absent.
     *
     * @param positionIds positions
     * @return position id to roles, in node order
     */
    @Transactional(readOnly = true)
    public Map<String, List<String>> roleTypesByPosition(Collection<String> positionIds) {
        List<String> ids = normalizeIds(positionIds);
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> roles = new LinkedHashMap<>();
        for (OrgPosition position : timesheetDailyPositions(positions.findActiveByPositionIdIn(ids))) {
            String role = position.getRoleType();
            if (role == null || role.isBlank()) {
                continue;
            }
            List<String> stored = roles.computeIfAbsent(position.getPositionId(), key -> new ArrayList<>());
            if (!stored.contains(role)) {
                stored.add(role);
            }
        }
        roles.replaceAll((id, stored) -> OrgRoleSet.normalizeList(stored));
        return roles;
    }

    /**
     * Occupants of many bindable positions. A position id that is itself a CCGID
     * with no seat resolves to that person, matching {@link #occupant(String)}.
     *
     * @param positionIds positions or CCGIDs
     * @return position id to occupant; vacant ids are absent
     */
    @Transactional(readOnly = true)
    public Map<String, Occupant> occupants(Collection<String> positionIds) {
        List<String> ids = normalizeIds(positionIds);
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<OrgSeat> seatRows = seats.findActiveByPositionIdIn(ids);
        Map<String, OrgPerson> peopleOnSeats = indexedPeople(seatRows.stream()
                .map(OrgSeat::getCcgid)
                .toList());
        Map<String, LinkedHashMap<String, OrgPerson>> grouped = new LinkedHashMap<>();
        for (OrgSeat seat : seatRows) {
            OrgPerson person = peopleOnSeats.get(upper(seat.getCcgid()));
            if (person == null || seat.getPositionId() == null || residualMyHrDaily(person.getCenter())) {
                continue;
            }
            grouped.computeIfAbsent(seat.getPositionId(), key -> new LinkedHashMap<>())
                    .putIfAbsent(upper(person.getCcgid()), person);
        }
        Map<String, Occupant> found = new LinkedHashMap<>();
        for (String positionId : ids) {
            LinkedHashMap<String, OrgPerson> seated = grouped.get(positionId);
            if (seated == null || seated.isEmpty()) {
                continue;
            }
            List<OrgPerson> ordered = seated.values().stream()
                    .sorted(Comparator.comparing(person -> upper(person.getCcgid())))
                    .toList();
            found.put(positionId, occupantOf(positionId, ordered));
        }
        List<String> missing = ids.stream().filter(id -> !found.containsKey(id)).toList();
        if (!missing.isEmpty()) {
            for (OrgPerson person : people.findActiveByCcgidIn(missing.stream().map(TimesheetReadService::upper).toList())) {
                if (residualMyHrDaily(person.getCenter())) {
                    continue;
                }
                String ccgid = upper(person.getCcgid());
                for (String positionId : missing) {
                    if (ccgid.equals(upper(positionId)) && !found.containsKey(positionId)) {
                        found.put(positionId, new Occupant(positionId, person.getCcgid(), person.getName()));
                    }
                }
            }
        }
        return found;
    }

    private Map<String, OrgPerson> indexedPeople(Collection<String> ccgids) {
        List<String> keys = ccgids.stream()
                .filter(id -> id != null && !id.isBlank())
                .map(TimesheetReadService::upper)
                .distinct()
                .toList();
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<String, OrgPerson> indexed = new LinkedHashMap<>();
        for (OrgPerson person : people.findActiveByCcgidIn(keys)) {
            indexed.putIfAbsent(upper(person.getCcgid()), person);
        }
        return indexed;
    }

    private static Occupant occupantOf(String positionId, List<OrgPerson> rows) {
        OrgPerson first = rows.getFirst();
        String names = rows.stream()
                .map(OrgPerson::getName)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .collect(Collectors.joining(", "));
        return new Occupant(positionId, first.getCcgid(), names.isBlank() ? first.getName() : names);
    }

    private static List<String> normalizeIds(Collection<String> positionIds) {
        if (positionIds == null || positionIds.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (String positionId : positionIds) {
            if (positionId != null && !positionId.isBlank()) {
                ids.add(positionId.trim());
            }
        }
        return List.copyOf(ids);
    }

    private static String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Positions below the seats this person holds. The person's own seats are not included.
     * When {@code roleTypes} is null, every descendant role is kept. The walk still passes
     * through roles that are not kept, so an Agent under a Supervisor is reachable from a
     * Sr Manager when only those two roles are requested.
     *
     * @param ccgid occupant
     * @param roleTypes roles to keep, or null for every descendant role
     * @return descendant position ids
     */
    @Transactional(readOnly = true)
    public List<String> descendantPositionIds(String ccgid, Set<String> roleTypes) {
        if (ccgid == null || ccgid.isBlank()) {
            return List.of();
        }
        List<OrgSeat> held = seats.findActiveByCcgid(ccgid.trim());
        if (held.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        Set<String> seen = new LinkedHashSet<>();
        Map<String, List<OrgPositionParent>> children = childrenByParent(parents.findActiveDailyEdges());
        for (OrgSeat seat : held) {
            if (seat.getPositionId() == null || seat.getPositionId().isBlank()
                    || seat.getRoleType() == null || seat.getRoleType().isBlank()) {
                continue;
            }
            collectDescendants(seat.getPositionId(), seat.getRoleType(), roleTypes, ids, seen, children);
        }
        return List.copyOf(ids);
    }

    private static Map<String, List<OrgPositionParent>> childrenByParent(List<OrgPositionParent> edges) {
        Map<String, List<OrgPositionParent>> children = new LinkedHashMap<>();
        for (OrgPositionParent edge : edges) {
            if (edge.getParentPositionId() == null || edge.getParentRoleType() == null) {
                continue;
            }
            children.computeIfAbsent(
                    edge.getParentPositionId() + "\0" + edge.getParentRoleType(),
                    key -> new ArrayList<>()).add(edge);
        }
        return children;
    }

    private static void collectDescendants(
            String positionId,
            String roleType,
            Set<String> roleTypes,
            Set<String> ids,
            Set<String> seen,
            Map<String, List<OrgPositionParent>> children) {
        if (!seen.add(positionId + "\0" + roleType)) {
            return;
        }
        for (OrgPositionParent edge : children.getOrDefault(positionId + "\0" + roleType, List.of())) {
            if (edge.getPositionId() == null || edge.getPositionId().isBlank()
                    || edge.getRoleType() == null || edge.getRoleType().isBlank()) {
                continue;
            }
            if (roleTypes == null || roleTypes.contains(edge.getRoleType())) {
                ids.add(edge.getPositionId());
            }
            collectDescendants(
                    edge.getPositionId(), edge.getRoleType(), roleTypes, ids, seen, children);
        }
    }

    /**
     * Positions in a Center that carry a role other than the given one.
     *
     * @param center GBS center
     * @param roleType role to exclude
     * @return position ids
     */
    @Transactional(readOnly = true)
    public List<String> positionIdsInCenterWithoutRole(String center, String roleType) {
        if (center == null || center.isBlank() || roleType == null || roleType.isBlank()) {
            return List.of();
        }
        return positions.findActivePositionIdsInCenterWithoutRole(center.trim(), roleType.trim());
    }

    /**
     * Every position node on this Center's active Daily snapshot, including Agent
     * and positions with no occupant.
     *
     * @param center GBS center
     * @return position ids
     */
    @Transactional(readOnly = true)
    public List<String> positionIdsInCenter(String center) {
        if (center == null || center.isBlank()) {
            return List.of();
        }
        return positions.findActivePositionIdsInCenter(center.trim());
    }

    /**
     * People who occupy these positions in the Center.
     *
     * @param positionIds positions
     * @return uppercase CCGIDs
     */
    @Transactional(readOnly = true)
    public List<String> occupantCcgids(Collection<String> positionIds) {
        if (positionIds == null || positionIds.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        List<OrgSeat> seatRows = seats.findActiveByPositionIdIn(positionIds);
        Map<String, OrgPerson> peopleOnSeats = indexedPeople(seatRows.stream()
                .map(OrgSeat::getCcgid)
                .toList());
        for (OrgSeat seat : seatRows) {
            OrgPerson person = peopleOnSeats.get(upper(seat.getCcgid()));
            if (person == null || residualMyHrDaily(person.getCenter())) {
                continue;
            }
            if (seat.getCcgid() != null && !seat.getCcgid().isBlank()) {
                ids.add(seat.getCcgid().trim().toUpperCase(Locale.ROOT));
            }
        }
        return List.copyOf(ids);
    }

    /**
     * People in a Center who occupy one of the given positions.
     *
     * @param center GBS center
     * @param positionIds positions whose occupants are eligible
     * @param name optional name / email / CCGID fragment
     * @param page 1-based page
     * @param pageSize page size
     * @return people
     */
    @Transactional(readOnly = true)
    public PageResponse<CenterPerson> peopleOccupyingPositions(
            String center, Collection<String> positionIds, String name, int page, int pageSize) {
        int safePage = Math.max(1, page);
        int safePageSize = Math.min(100, Math.max(1, pageSize));
        if (center == null || center.isBlank() || positionIds == null || positionIds.isEmpty()) {
            return new PageResponse<>(List.of(), safePage, safePageSize, 0, 1);
        }
        String needle = name == null ? "" : name.trim();
        var rows = people.findActiveOccupantsInCenter(
                center.trim(), positionIds, needle, PageRequest.of(safePage - 1, safePageSize));
        return PageResponse.from(
                rows,
                person -> new CenterPerson(person.getCcgid(), person.getName(), null, person.getEmail()));
    }

    /**
     * Position occupied by a person for a role.
     *
     * @param ccgid occupant
     * @param roleType SUPERVISOR / SR_MANAGER / DOMAIN_HEAD
     * @return position ids
     */
    @Transactional(readOnly = true)
    public List<String> positionsForRole(String ccgid, String roleType) {
        if (ccgid == null || ccgid.isBlank() || roleType == null || roleType.isBlank()) {
            return List.of();
        }
        return seats.findActivePositionIdsByCcgidAndRole(ccgid.trim(), roleType.trim());
    }

    /**
     * Occupants of a bindable position. Display name lists every occupant when
     * more than one person shares the seat; {@code ccgid} is the first by CCGID.
     * When {@code positionId} is itself a CCGID with no seat, the person identity
     * is returned so Center Roles can assign people who are in the Center but
     * not on an RST Production line.
     *
     * @param positionId position or CCGID
     * @return occupant when present
     */
    @Transactional(readOnly = true)
    public Occupant occupant(String positionId) {
        if (positionId == null || positionId.isBlank()) {
            return null;
        }
        List<OrgPerson> rows = timesheetDailyPeople(people.findActiveByPositionId(positionId));
        if (rows.isEmpty()) {
            return people.findActiveByCcgid(positionId.trim())
                    .filter(this::timesheetDailyPerson)
                    .map(person -> new Occupant(positionId, person.getCcgid(), person.getName()))
                    .orElse(null);
        }
        OrgPerson first = rows.getFirst();
        String names = rows.stream()
                .map(OrgPerson::getName)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .collect(Collectors.joining(", "));
        return new Occupant(positionId, first.getCcgid(), names.isBlank() ? first.getName() : names);
    }

    /**
     * Every person seated on this position in the Center. Does not treat the id as a CCGID.
     *
     * @param center GBS center
     * @param positionId Timesheet position
     * @return occupant CCGIDs, ordered by CCGID
     */
    @Transactional(readOnly = true)
    public List<String> occupantCcgids(String center, String positionId) {
        if (center == null || center.isBlank() || positionId == null || positionId.isBlank()) {
            return List.of();
        }
        String trimmedCenter = center.trim();
        return timesheetDailyPeople(people.findActiveByPositionId(positionId.trim())).stream()
                .filter(person -> trimmedCenter.equals(person.getCenter()))
                .map(OrgPerson::getCcgid)
                .filter(ccgid -> ccgid != null && !ccgid.isBlank())
                .distinct()
                .toList();
    }

    /**
     * Position this person currently occupies.
     *
     * @param ccgid identity
     * @return position ids
     */
    @Transactional(readOnly = true)
    public List<String> heldPositionIds(String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            return List.of();
        }
        Optional<OrgPerson> person = people.findActiveByCcgid(ccgid.trim());
        if (person.isPresent() && residualMyHrDaily(person.get().getCenter())) {
            return List.of();
        }
        return seats.findActiveByCcgid(ccgid.trim()).stream()
                .map(OrgSeat::getPositionId)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
    }

    /**
     * Timesheet seat used when SSO NAME is {@code USER}.
     *
     * @param ccgid identity
     * @return roleType, center, and display fields when the person occupies a position
     */
    @Transactional(readOnly = true)
    public Optional<ProductSeat> findActiveProductSeat(String ccgid) {
        return findActivePerson(ccgid).flatMap(person -> {
            List<OrgSeat> occupied = seats.findActiveByCcgid(person.getCcgid());
            if (occupied.isEmpty()) {
                return Optional.empty();
            }
            Set<String> roleTypes = new LinkedHashSet<>();
            for (OrgSeat seat : occupied) {
                if (seat.getRoleType() != null && !seat.getRoleType().isBlank()) {
                    roleTypes.add(seat.getRoleType().trim().toUpperCase(Locale.ROOT));
                }
            }
            roleTypes = new LinkedHashSet<>(OrgRoleSet.normalize(roleTypes));
            if (roleTypes.isEmpty()) {
                return Optional.empty();
            }
            String center = firstNonBlank(
                    person.getCenter(),
                    syncRuns.findById(person.getSyncRunId()).map(SourceSnapshot::getCenter).orElse(null));
            return Optional.of(new ProductSeat(Set.copyOf(roleTypes), center, person.getName(), person.getEmail()));
        });
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first.trim();
        }
        return second == null || second.isBlank() ? null : second.trim();
    }

    /**
     * Active Daily person by CCGID.
     *
     * @param ccgid identity
     * @return person when present
     */
    @Transactional(readOnly = true)
    public Optional<OrgPerson> findActivePerson(String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            return Optional.empty();
        }
        return people.findActiveByCcgid(ccgid.trim());
    }

    /**
     * ACTIVE Daily people for the given CCGIDs, keyed by uppercase CCGID.
     *
     * @param ccgids identities
     * @return people
     */
    @Transactional(readOnly = true)
    public Map<String, OrgPerson> findActivePeopleByCcgids(Collection<String> ccgids) {
        if (ccgids == null || ccgids.isEmpty()) {
            return Map.of();
        }
        List<String> keys = ccgids.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(value -> value.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<String, OrgPerson> result = new HashMap<>();
        for (OrgPerson person : people.findActiveByCcgidIn(keys)) {
            if (person.getCcgid() == null || person.getCcgid().isBlank()) {
                continue;
            }
            result.put(person.getCcgid().toUpperCase(Locale.ROOT), person);
        }
        return result;
    }

    /**
     * People across centers matching name, email or CCGID.
     *
     * @param query name / email / CCGID fragment
     * @param page 1-based page
     * @param pageSize page size
     * @return people
     */
    @Transactional(readOnly = true)
    public PageResponse<ListedPerson> searchActivePeople(String query, int page, int pageSize) {
        int safePage = Math.max(1, page);
        int safePageSize = Math.min(100, Math.max(1, pageSize));
        String needle = query == null ? "" : query.trim();
        return PageResponse.from(
                people.findActiveByNameOrCcgid(needle, PageRequest.of(safePage - 1, safePageSize)),
                person -> new ListedPerson(person.getCcgid(), person.getName(), person.getCenter()));
    }

    /**
     * People in a Center. {@code positionId} is filled when they occupy a
     * bindable seat; otherwise it is null.
     *
     * @param center GBS center
     * @param name optional name / CCGID / emp id / email / job role fragment
     * @param page 1-based page
     * @param pageSize page size
     * @return people
     */
    @Transactional(readOnly = true)
    public PageResponse<CenterPerson> peopleInCenter(String center, String name, int page, int pageSize) {
        if (center == null || center.isBlank()) {
            int safePage = Math.max(1, page);
            int safePageSize = Math.min(100, Math.max(1, pageSize));
            return new PageResponse<>(List.of(), safePage, safePageSize, 0, 1);
        }
        int safePage = Math.max(1, page);
        int safePageSize = Math.min(100, Math.max(1, pageSize));
        String needle = name == null ? "" : name.trim();
        var rows = people.findActiveByCenter(center.trim(), needle, PageRequest.of(safePage - 1, safePageSize));
        Map<String, String> positionByCcgid = positionIdsByCcgid(
                rows.getContent().stream().map(OrgPerson::getCcgid).toList());
        return PageResponse.from(
                rows,
                person -> new CenterPerson(
                        person.getCcgid(),
                        person.getName(),
                        positionByCcgid.get(person.getCcgid().toUpperCase(Locale.ROOT)),
                        person.getEmail()));
    }

    /**
     * Whether this Daily position belongs to the Center, including a vacant seat.
     *
     * @param center GBS center
     * @param positionId Timesheet position
     * @return true when present on that Center's ACTIVE Daily snapshot
     */
    @Transactional(readOnly = true)
    public boolean positionInCenter(String center, String positionId) {
        if (center == null || center.isBlank() || positionId == null || positionId.isBlank()) {
            return false;
        }
        return positions.existsActiveDailyPositionInCenter(positionId.trim(), center.trim());
    }

    /**
     * Occupant of a position or CCGID in this Timesheet Center.
     *
     * @param center GBS center
     * @param key position or CCGID
     * @return occupant when present in that Center's Daily
     */
    @Transactional(readOnly = true)
    public Occupant occupantInCenter(String center, String key) {
        if (center == null || center.isBlank() || key == null || key.isBlank()) {
            return null;
        }
        String trimmedCenter = center.trim();
        String trimmed = key.trim();
        List<OrgPerson> seated = timesheetDailyPeople(people.findActiveByPositionId(trimmed)).stream()
                .filter(person -> trimmedCenter.equals(person.getCenter()))
                .toList();
        if (!seated.isEmpty()) {
            return occupantOf(trimmed, seated);
        }
        return people.findActiveByCcgid(trimmed)
                .filter(this::timesheetDailyPerson)
                .filter(person -> trimmedCenter.equals(person.getCenter()))
                .map(person -> new Occupant(trimmed, person.getCcgid(), person.getName()))
                .orElse(null);
    }

    /**
     * Distinct domains present for a Center in ACTIVE Monthly scope.
     *
     * @param center GBS center
     * @return domains
     */
    @Transactional(readOnly = true)
    public List<String> domainsInCenter(String center) {
        if (center == null || center.isBlank()) {
            return List.of();
        }
        return scopes.findActiveDomainsByCenter(center.trim());
    }

    /**
     * Whether this person still appears in the Center.
     *
     * @param ccgid identity
     * @param center GBS center
     * @return true when present
     */
    @Transactional(readOnly = true)
    public boolean personInCenter(String ccgid, String center) {
        if (ccgid == null || ccgid.isBlank() || center == null || center.isBlank()) {
            return false;
        }
        return people.existsActiveInCenter(ccgid.trim(), center.trim());
    }

    /**
     * Distinct GBS centers from ACTIVE Daily people and Monthly scopes (union, sorted).
     *
     * @return centers
     */
    @Transactional(readOnly = true)
    public List<String> activeCenters() {
        return java.util.stream.Stream.concat(
                        people.findActiveCenters().stream(), scopes.findActiveCenters().stream())
                .filter(center -> center != null && !center.isBlank())
                .map(String::trim)
                .distinct()
                .sorted()
                .toList();
    }

    /**
     * ACTIVE Daily header for a Center when one exists.
     *
     * @param center GBS center
     * @return daily snapshot, or empty
     */
    @Transactional(readOnly = true)
    public Optional<ActiveSnapshot> findActiveDaily(String center) {
        return findActive("DAILY", center);
    }

    /**
     * ACTIVE Monthly header for a Center when one exists.
     *
     * @param center GBS center
     * @return monthly snapshot, or empty
     */
    @Transactional(readOnly = true)
    public Optional<ActiveSnapshot> findActiveMonthly(String center) {
        return findActive("MONTHLY", center);
    }

    private LocalDate findActiveMonthlySyncDate(String center, String supervisorPositionId, String pl3Code) {
        if (center == null || center.isBlank() || supervisorPositionId == null || pl3Code == null) {
            return null;
        }
        return kpis.findActiveKpis(supervisorPositionId, pl3Code, center.trim()).stream()
                .map(SupervisorDeliveryHc::getSyncRunId)
                .findFirst()
                .flatMap(syncRuns::findById)
                .map(SourceSnapshot::getSyncDate)
                .orElse(null);
    }

    /**
     * Parent position of a position.
     *
     * @param positionId child
     * @return parent id
     */
    @Transactional(readOnly = true)
    public String parentPositionId(String positionId) {
        if (positionId == null || positionId.isBlank()) {
            return null;
        }
        if (timesheetDailyPositions(positions.findActiveByPositionId(positionId.trim())).isEmpty()) {
            return null;
        }
        List<OrgPositionParent> edges = parents.findActiveByPositionId(positionId.trim());
        List<OrgPositionParent> supervisorEdges = edges.stream()
                .filter(edge -> "SUPERVISOR".equals(edge.getRoleType()))
                .toList();
        List<OrgPositionParent> chosen = supervisorEdges.isEmpty() ? edges : supervisorEdges;
        if (chosen.size() != 1) {
            return null;
        }
        return chosen.getFirst().getParentPositionId();
    }

    /**
     * Job title from the person's ACTIVE Daily identity.
     *
     * @param ccgid identity
     * @return emp_job_role when present
     */
    @Transactional(readOnly = true)
    public String findActiveJobRole(String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            return null;
        }
        return people.findActiveByCcgid(ccgid.trim())
                .map(OrgPerson::getJobRole)
                .filter(value -> value != null && !value.isBlank())
                .orElse(null);
    }

    private Map<String, String> positionIdsByCcgid(List<String> ccgids) {
        if (ccgids == null || ccgids.isEmpty()) {
            return Map.of();
        }
        Map<String, String> positionByCcgid = new LinkedHashMap<>();
        for (OrgSeat seat : seats.findActiveByCcgidIn(ccgids)) {
            positionByCcgid.putIfAbsent(seat.getCcgid().toUpperCase(Locale.ROOT), seat.getPositionId());
        }
        return positionByCcgid;
    }

    /**
     * Dashboard obligations from Monthly scope.
     *
     * @return scopes
     */
    @Transactional(readOnly = true)
    public List<MonthlyScope> dashboardObligations() {
        return scopes.findActiveDashboardObligations();
    }

    /**
     * Dashboard universe: ACTIVE Monthly Delivery HC rows.
     *
     * @return KPI rows
     */
    @Transactional(readOnly = true)
    public List<SupervisorDeliveryHc> dashboardKpis() {
        return kpis.findActiveDashboardKpis();
    }

    /**
     * Total Monthly HC.
     *
     * @return hc
     */
    @Transactional(readOnly = true)
    public BigDecimal sumActiveHeadcount() {
        BigDecimal total = kpis.sumActiveHeadcount();
        return total == null ? BigDecimal.ZERO : total;
    }

    private List<OrgPosition> timesheetDailyPositions(List<OrgPosition> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream().filter(this::timesheetDailyPosition).toList();
    }

    private List<OrgPerson> timesheetDailyPeople(List<OrgPerson> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream().filter(this::timesheetDailyPerson).toList();
    }

    private boolean timesheetDailyPosition(OrgPosition position) {
        return position != null && !residualMyHrDaily(position.getCenter());
    }

    private boolean timesheetDailyPerson(OrgPerson person) {
        return person != null && !residualMyHrDaily(person.getCenter());
    }

    /**
     * Residual Daily rows for a Center that now uses MyHR stay out of Timesheet reads.
     */
    private boolean residualMyHrDaily(String center) {
        String canonical = RstCenters.canonicalize(center);
        return canonical != null && CenterSource.MYHR_SKPI.equals(centerSources.sourceMode(canonical));
    }

    public record ActiveSnapshots(List<ActiveSnapshot> org, List<ActiveSnapshot> kpi) {
    }

    public record ActiveSnapshot(UUID id, String kind, String center, LocalDate syncDate, int rowCount) {
    }

    public record TeamAgent(String ccgid, String name, String email) {
    }

    public record HierarchyCandidate(
            String supervisorPositionId,
            String center,
            String domain,
            String pl1,
            String pl2,
            String pl3Code,
            String pl3Name) {
    }

    public record KpiCandidate(
            String carrier, String site, String customerCountry, BigDecimal deliveryHc) {
    }

    public record Occupant(String positionId, String ccgid, String name) {
    }

    public record CenterPerson(String ccgid, String name, String positionId, String email) {
    }

    public record ListedPerson(String ccgid, String name, String center) {
    }

    /**
     * Occupied Timesheet seats for an SSO USER login.
     *
     * @param roleTypes AGENT / SUPERVISOR / SR_MANAGER held by the person
     * @param center GBS center
     * @param displayName Timesheet name
     * @param email Timesheet email
     */
    public record ProductSeat(Set<String> roleTypes, String center, String displayName, String email) {
    }
}
