package com.cmacgm.gbs.rst.api.workforce;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.security.RstCenters;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetAlignment;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.ActiveSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.CenterPerson;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.HierarchyCandidate;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.KpiCandidate;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.Occupant;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetReadService.ProductSeat;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPerson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Routes org and Delivery HC reads by the Center's data source.
 * Timesheet centers stay on Daily and Monthly. MyHR centers use MyHR seats and SKPI.
 * The two sources never mix for one Center: a Timesheet Center is never read from
 * MyHR/SKPI, and a MyHR Center is never read from Daily/Monthly (including residual
 * Daily rows after a source switch).
 */
@Service
@Transactional(readOnly = true)
public class WorkforceRead {

    private final TimesheetReadService timesheet;
    private final MyHrWorkforceSource myHr;
    private final CenterSourceService centerSources;

    /**
     * @param timesheet Daily and Monthly reads
     * @param myHr MyHR and SKPI reads
     * @param centerSources center source mode
     */
    public WorkforceRead(
            TimesheetReadService timesheet,
            MyHrWorkforceSource myHr,
            CenterSourceService centerSources) {
        this.timesheet = timesheet;
        this.myHr = myHr;
        this.centerSources = centerSources;
    }

    /**
     * @param center GBS center
     * @return true when the Center uses MyHR and SKPI
     */
    public boolean myHrCenter(String center) {
        String canonical = RstCenters.canonicalize(center);
        return canonical != null && CenterSource.MYHR_SKPI.equals(centerSources.sourceMode(canonical));
    }

    /**
     * @param center GBS center
     * @return TIMESHEET or MYHR_SKPI for the Center's current source
     */
    public String sourceMode(String center) {
        String canonical = RstCenters.canonicalize(center);
        if (canonical == null) {
            return CenterSource.TIMESHEET;
        }
        return centerSources.sourceMode(canonical);
    }

    /**
     * @param ccgid identity
     * @return true when the person is served by MyHR for a MyHR Center
     */
    public boolean usesMyHr(String ccgid) {
        return myHr.serves(ccgid);
    }

    /**
     * @param ccgid identity
     * @return true when the person may be read from Timesheet (not a MyHR person, and
     *         not a residual Daily row for a Center that is now MyHR)
     */
    public boolean usesTimesheet(String ccgid) {
        return !myHr.serves(ccgid) && !residualDailyInMyHrCenter(ccgid);
    }

    /**
     * @param positionId position
     * @return true when the position is anchored in a MyHR Center
     */
    public boolean positionUsesMyHr(String positionId) {
        return positionId != null
                && !positionId.isBlank()
                && myHr.servesPosition(positionId.trim());
    }

    /**
     * @param positionId position
     * @return true when the position sits on a Timesheet Center's Daily
     */
    public boolean positionUsesTimesheet(String positionId) {
        if (positionId == null || positionId.isBlank()) {
            return false;
        }
        return timesheetOwned(List.of(positionId.trim())).contains(positionId.trim());
    }

    /**
     * @param ccgid identity
     * @return occupied product seat from the Center's current source
     */
    public Optional<ProductSeat> findActiveProductSeat(String ccgid) {
        if (myHr.serves(ccgid)) {
            return myHr.productSeat(ccgid);
        }
        if (residualDailyInMyHrCenter(ccgid)) {
            return Optional.empty();
        }
        return timesheet.findActiveProductSeat(ccgid).filter(seat -> !myHrCenter(seat.center()));
    }

    /**
     * @param ccgid identity
     * @return person from the Center's current source
     */
    public Optional<OrgPerson> findActivePerson(String ccgid) {
        if (myHr.serves(ccgid)) {
            return myHr.findPerson(ccgid);
        }
        return timesheet.findActivePerson(ccgid).filter(person -> !myHrCenter(person.getCenter()));
    }

    /**
     * @param ccgids identities
     * @return people from each identity's current source
     */
    public Map<String, OrgPerson> findActivePeopleByCcgids(Collection<String> ccgids) {
        Map<String, OrgPerson> myHrPeople = myHr.findPeople(ccgids);
        Map<String, OrgPerson> result = new LinkedHashMap<>(myHrPeople);
        timesheet.findActivePeopleByCcgids(ccgids).forEach((ccgid, person) -> {
            if (!myHrCenter(person.getCenter())) {
                result.putIfAbsent(ccgid, person);
            }
        });
        return result;
    }

    /**
     * @param ccgid identity
     * @return display name from the current source, else the CCGID
     */
    public String displayNameByCcgid(String ccgid) {
        if (myHr.serves(ccgid)) {
            return myHr.displayName(ccgid);
        }
        if (residualDailyInMyHrCenter(ccgid)) {
            return ccgid == null ? null : ccgid.trim();
        }
        return timesheet.displayNameByCcgid(ccgid);
    }

    /**
     * @param ccgid identity
     * @return name when the current source has one
     */
    public Optional<String> findDisplayName(String ccgid) {
        if (myHr.serves(ccgid)) {
            return myHr.findDisplayName(ccgid);
        }
        if (residualDailyInMyHrCenter(ccgid)) {
            return Optional.empty();
        }
        return timesheet.findDisplayName(ccgid);
    }

    /**
     * @param ccgid identity
     * @return Center from the current source
     */
    public Optional<String> findActiveCenter(String ccgid) {
        if (myHr.serves(ccgid)) {
            return myHr.findCenter(ccgid);
        }
        return timesheet.findActiveCenter(ccgid).filter(center -> !myHrCenter(center));
    }

    /**
     * @param ccgid identity
     * @return job role from the current source
     */
    public String findActiveJobRole(String ccgid) {
        if (myHr.serves(ccgid)) {
            return myHr.jobRole(ccgid);
        }
        if (residualDailyInMyHrCenter(ccgid)) {
            return null;
        }
        return timesheet.findActiveJobRole(ccgid);
    }

    /**
     * @param center GBS center
     * @param key position or CCGID
     * @return occupant in that Center's current source
     */
    public Occupant occupantInCenter(String center, String key) {
        if (myHrCenter(center)) {
            return myHr.occupantInCenter(center, key);
        }
        return timesheet.occupantInCenter(center, key);
    }

    /**
     * @param positionId position or CCGID
     * @return occupant from the source that owns the position
     */
    public Occupant occupant(String positionId) {
        if (positionId == null || positionId.isBlank()) {
            return null;
        }
        String id = positionId.trim();
        if (timesheetOwned(List.of(id)).contains(id)) {
            return timesheet.occupant(id);
        }
        if (myHr.servesPosition(id)) {
            return myHr.occupant(id);
        }
        return null;
    }

    /**
     * Occupants for positions already known to belong to one Center. A Timesheet
     * center reads Daily only. A MyHR center reads MyHR only.
     *
     * @param center GBS center
     * @param positionIds positions
     * @return position id to occupant; vacant ids are absent
     */
    public Map<String, Occupant> occupants(String center, Collection<String> positionIds) {
        List<String> ids = normalizeIds(positionIds);
        boolean mine = myHrCenter(center);
        if (ids.isEmpty()) {
            return Map.of();
        }
        return mine ? myHr.occupants(ids) : timesheet.occupants(ids);
    }

    /**
     * @param positionIds positions or CCGIDs
     * @return position id to occupant; vacant ids are absent
     */
    public Map<String, Occupant> occupants(Collection<String> positionIds) {
        SourceSplit split = split(positionIds);
        if (split.isEmpty()) {
            return Map.of();
        }
        Map<String, Occupant> found = new LinkedHashMap<>();
        if (!split.myHrIds().isEmpty()) {
            found.putAll(myHr.occupants(split.myHrIds()));
        }
        if (!split.timesheetIds().isEmpty()) {
            found.putAll(timesheet.occupants(split.timesheetIds()));
        }
        return found;
    }

    /**
     * @param positionId child position
     * @return parent position from the current source
     */
    public String parentPositionId(String positionId) {
        if (positionId == null || positionId.isBlank()) {
            return null;
        }
        String id = positionId.trim();
        if (timesheetOwned(List.of(id)).contains(id)) {
            return timesheet.parentPositionId(id);
        }
        if (myHr.servesPosition(id)) {
            return myHr.parentPositionId(id);
        }
        return null;
    }

    /**
     * @param ccgid occupant
     * @param roleType role
     * @return position ids
     */
    public List<String> positionsForRole(String ccgid, String roleType) {
        if (myHr.serves(ccgid)) {
            return myHr.positionsForRole(ccgid, roleType);
        }
        if (residualDailyInMyHrCenter(ccgid)) {
            return List.of();
        }
        return timesheet.positionsForRole(ccgid, roleType);
    }

    /**
     * @param positionId position
     * @return roles
     */
    public List<String> roleTypesOfPosition(String positionId) {
        if (positionId == null || positionId.isBlank()) {
            return List.of();
        }
        String id = positionId.trim();
        if (timesheetOwned(List.of(id)).contains(id)) {
            return timesheet.roleTypesOfPosition(id);
        }
        if (myHr.servesPosition(id)) {
            return myHr.roleTypesOfPosition(id);
        }
        return List.of();
    }

    /**
     * Roles for positions already known to belong to one Center.
     *
     * @param center GBS center
     * @param positionIds positions
     * @return position id to roles; positions with no node are absent
     */
    public Map<String, List<String>> roleTypesByPosition(String center, Collection<String> positionIds) {
        List<String> ids = normalizeIds(positionIds);
        if (ids.isEmpty()) {
            return Map.of();
        }
        if (myHrCenter(center)) {
            return myHr.roleTypesByPosition(ids);
        }
        return timesheet.roleTypesByPosition(ids);
    }

    /**
     * @param positionIds positions
     * @return position id to roles; positions with no node are absent
     */
    public Map<String, List<String>> roleTypesByPosition(Collection<String> positionIds) {
        SourceSplit split = split(positionIds);
        if (split.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> roles = new LinkedHashMap<>();
        if (!split.myHrIds().isEmpty()) {
            roles.putAll(myHr.roleTypesByPosition(split.myHrIds()));
        }
        if (!split.timesheetIds().isEmpty()) {
            roles.putAll(timesheet.roleTypesByPosition(split.timesheetIds()));
        }
        return roles;
    }

    /**
     * @param ccgid identity
     * @return occupied position ids
     */
    public List<String> heldPositionIds(String ccgid) {
        if (myHr.serves(ccgid)) {
            return myHr.heldPositionIds(ccgid);
        }
        if (residualDailyInMyHrCenter(ccgid)) {
            return List.of();
        }
        return timesheet.heldPositionIds(ccgid);
    }

    /**
     * @param ccgid occupant
     * @param roleTypes roles to keep, or null for every descendant role
     * @return descendant position ids
     */
    public List<String> descendantPositionIds(String ccgid, Set<String> roleTypes) {
        if (myHr.serves(ccgid)) {
            return myHr.descendantPositionIds(ccgid, roleTypes);
        }
        if (residualDailyInMyHrCenter(ccgid)) {
            return List.of();
        }
        return timesheet.descendantPositionIds(ccgid, roleTypes);
    }

    /**
     * @param center GBS center
     * @param roleType role to exclude
     * @return position ids
     */
    public List<String> positionIdsInCenterWithoutRole(String center, String roleType) {
        if (myHrCenter(center)) {
            return myHr.positionIdsInCenterWithoutRole(center, roleType);
        }
        return timesheet.positionIdsInCenterWithoutRole(center, roleType);
    }

    /**
     * @param center GBS center
     * @return every position in that Center's current source, including Agent
     */
    public List<String> positionIdsInCenter(String center) {
        if (myHrCenter(center)) {
            return myHr.positionIdsInCenter(center);
        }
        return timesheet.positionIdsInCenter(center);
    }

    /**
     * @param positionIds positions
     * @return uppercase CCGIDs from whichever source holds each position
     */
    public List<String> occupantCcgids(Collection<String> positionIds) {
        List<String> normalized = normalizeIds(positionIds);
        if (normalized.isEmpty()) {
            return List.of();
        }
        SourceSplit split = split(normalized);
        LinkedHashSet<String> ccgids = new LinkedHashSet<>();
        if (!split.myHrIds().isEmpty()) {
            ccgids.addAll(myHr.occupantCcgids(split.myHrIds()));
        }
        if (!split.timesheetIds().isEmpty()) {
            ccgids.addAll(timesheet.occupantCcgids(split.timesheetIds()));
        }
        return List.copyOf(ccgids);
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

    /**
     * @param center GBS center
     * @param name optional fragment
     * @param page 1-based page
     * @param pageSize page size
     * @return people
     */
    public PageResponse<CenterPerson> peopleInCenter(String center, String name, int page, int pageSize) {
        if (myHrCenter(center)) {
            return myHr.peopleInCenter(center, name, page, pageSize);
        }
        return timesheet.peopleInCenter(center, name, page, pageSize);
    }

    /**
     * @param center GBS center
     * @param positionIds positions
     * @param name optional fragment
     * @param page 1-based page
     * @param pageSize page size
     * @return people
     */
    public PageResponse<CenterPerson> peopleOccupyingPositions(
            String center, Collection<String> positionIds, String name, int page, int pageSize) {
        if (myHrCenter(center)) {
            return myHr.peopleOccupyingPositions(center, positionIds, name, page, pageSize);
        }
        return timesheet.peopleOccupyingPositions(center, positionIds, name, page, pageSize);
    }

    /**
     * @param ccgid identity
     * @param center GBS center
     * @return true when the person is in that Center's current source
     */
    public boolean personInCenter(String ccgid, String center) {
        if (myHrCenter(center)) {
            return myHr.personInCenter(ccgid, center);
        }
        return timesheet.personInCenter(ccgid, center);
    }

    /**
     * @param center GBS center
     * @param positionId position
     * @return true when the position belongs to that Center's current source
     */
    public boolean positionInCenter(String center, String positionId) {
        if (myHrCenter(center)) {
            return myHr.positionInCenter(center, positionId);
        }
        return timesheet.positionInCenter(center, positionId);
    }

    /**
     * People bound to a Center Role key. A position returns every occupant in the
     * Center. A CCGID returns that person when they belong to the Center.
     *
     * @param center GBS center
     * @param key position or CCGID
     * @return CCGIDs, possibly empty
     */
    public List<String> boundCcgids(String center, String key) {
        if (center == null || center.isBlank() || key == null || key.isBlank()) {
            return List.of();
        }
        if (positionInCenter(center, key)) {
            return occupantCcgids(center, key);
        }
        if (!personInCenter(key, center)) {
            return List.of();
        }
        return findActivePerson(key)
                .map(OrgPerson::getCcgid)
                .filter(ccgid -> ccgid != null && !ccgid.isBlank())
                .map(List::of)
                .orElse(List.of());
    }

    /**
     * @param center GBS center
     * @param positionId position
     * @return occupant CCGIDs in that Center's current source
     */
    public List<String> occupantCcgids(String center, String positionId) {
        if (myHrCenter(center)) {
            return myHr.occupantCcgids(center, positionId);
        }
        return timesheet.occupantCcgids(center, positionId);
    }

    /**
     * @param center GBS center
     * @return domains from Monthly or SKPI
     */
    public List<String> domainsInCenter(String center) {
        if (myHrCenter(center)) {
            return myHr.domainsInCenter(center);
        }
        return timesheet.domainsInCenter(center);
    }

    /**
     * @param supervisorCcgid supervisor
     * @return processes this Supervisor can select
     */
    public List<HierarchyCandidate> supervisorHierarchy(String supervisorCcgid) {
        if (myHr.serves(supervisorCcgid)) {
            return myHr.supervisorHierarchy(supervisorCcgid);
        }
        if (residualDailyInMyHrCenter(supervisorCcgid)) {
            return List.of();
        }
        return timesheet.supervisorHierarchy(supervisorCcgid).stream()
                .filter(item -> !myHrCenter(item.center()))
                .toList();
    }

    /**
     * @param supervisorPositionId supervisor position
     * @return processes that position can select
     */
    public List<HierarchyCandidate> hierarchyForPosition(String supervisorPositionId) {
        if (supervisorPositionId == null || supervisorPositionId.isBlank()) {
            return List.of();
        }
        String id = supervisorPositionId.trim();
        if (timesheetOwned(List.of(id)).contains(id)) {
            return timesheet.hierarchyForPosition(id).stream()
                    .filter(item -> !myHrCenter(item.center()))
                    .toList();
        }
        if (myHr.servesPosition(id)) {
            return myHr.hierarchyForPosition(id);
        }
        return List.of();
    }

    /**
     * @param positionId supervisor position
     * @param pl3Code process
     * @param center GBS center
     * @return true when the position can still use the process
     */
    public boolean positionHasScope(String positionId, String pl3Code, String center) {
        if (myHrCenter(center)) {
            return myHr.positionHasScope(positionId, pl3Code, center);
        }
        return timesheet.positionHasScope(positionId, pl3Code, center);
    }

    /**
     * Agents who can currently use a Toolkit for this Supervisor position and PL3.
     * Timesheet centers use Daily reporting plus Monthly scope. MyHR centers use
     * MyHR reporting plus SKPI process presence. Process presence does not require
     * the Supervisor seat to be occupied (aligned with {@link #agentCanUse}).
     *
     * @param supervisorPositionId toolkit supervisor position
     * @param pl3Code process
     * @param center GBS center
     * @return source mode, whether the process is still in scope, and the agents
     */
    public ToolkitScopeAgents toolkitScopeAgents(
            String supervisorPositionId, String pl3Code, String center) {
        String canonical = RstCenters.canonicalize(center);
        String sourceMode = canonical == null
                ? CenterSource.TIMESHEET
                : centerSources.sourceMode(canonical);
        boolean useMyHr = canonical != null && myHrCenter(canonical);
        boolean processInScope = canonical != null
                && (useMyHr
                        ? myHr.processInScope(pl3Code, canonical)
                        : timesheet.positionHasScope(supervisorPositionId, pl3Code, canonical));
        List<ScopeAgent> agents = List.of();
        if (processInScope) {
            agents = useMyHr
                    ? myHr.agentsReportingTo(supervisorPositionId, canonical)
                    : timesheet.agentsReportingTo(supervisorPositionId, canonical);
        }
        String emptyReason = null;
        if (!processInScope) {
            emptyReason = "PROCESS_OUT_OF_SCOPE";
        } else if (agents.isEmpty()) {
            emptyReason = "NO_AGENTS";
        }
        return new ToolkitScopeAgents(sourceMode, processInScope, emptyReason, agents);
    }

    public record ToolkitScopeAgents(
            String sourceMode,
            boolean processInScope,
            String emptyReason,
            List<ScopeAgent> agents) {
    }

    /**
     * @param ccgid supervisor
     * @param supervisorPositionId position
     * @param pl3Code process
     * @param center GBS center
     * @return true when this Supervisor can use the process
     */
    public boolean supervisorOwnsScope(
            String ccgid, String supervisorPositionId, String pl3Code, String center) {
        if (myHrCenter(center)) {
            return myHr.supervisorOwnsScope(ccgid, supervisorPositionId, pl3Code, center);
        }
        return timesheet.supervisorOwnsScope(ccgid, supervisorPositionId, pl3Code, center);
    }

    /**
     * @param ccgid agent
     * @param supervisorPositionId toolkit supervisor position
     * @param pl3Code process
     * @param center GBS center
     * @return true when the Agent can use the Toolkit
     */
    public boolean agentCanUse(
            String ccgid, String supervisorPositionId, String pl3Code, String center) {
        if (myHrCenter(center)) {
            return myHr.agentCanUse(ccgid, supervisorPositionId, pl3Code, center);
        }
        return timesheet.agentCanUse(ccgid, supervisorPositionId, pl3Code, center);
    }

    /**
     * @param agentPositionId covered Agent position
     * @param supervisorPositionId toolkit supervisor position
     * @param pl3Code process
     * @param center GBS center
     * @return true when the covered position can use the Toolkit
     */
    public boolean agentPositionCanUse(
            String agentPositionId, String supervisorPositionId, String pl3Code, String center) {
        if (myHrCenter(center)) {
            return myHr.agentPositionCanUse(agentPositionId, supervisorPositionId, pl3Code, center);
        }
        return timesheet.agentPositionCanUse(agentPositionId, supervisorPositionId, pl3Code, center);
    }

    /**
     * @param center GBS center
     * @param supervisorPositionId supervisor position; ignored for a MyHR center
     * @param pl3Code process
     * @return countries
     */
    public List<String> countries(String center, String supervisorPositionId, String pl3Code) {
        if (myHrCenter(center)) {
            return myHr.countries(center, pl3Code);
        }
        return timesheet.countries(center, supervisorPositionId, pl3Code);
    }

    /**
     * @param center GBS center
     * @param supervisorPositionId supervisor position; ignored for a MyHR center
     * @param pl3Code process
     * @param countries selected countries
     * @return Delivery HC candidates
     */
    public List<KpiCandidate> kpis(
            String center, String supervisorPositionId, String pl3Code, List<String> countries) {
        if (myHrCenter(center)) {
            return myHr.kpis(center, pl3Code, countries);
        }
        return timesheet.kpis(center, supervisorPositionId, pl3Code, countries);
    }

    /**
     * @param center GBS center
     * @param supervisorPositionId supervisor position; ignored for a MyHR center
     * @param pl3Code process
     * @param keys persisted keys
     * @return alignment against the current Delivery HC
     */
    public TimesheetAlignment align(
            String center, String supervisorPositionId, String pl3Code, List<TimesheetAlignment.Key> keys) {
        if (myHrCenter(center)) {
            return myHr.align(center, pl3Code, keys);
        }
        return timesheet.align(center, supervisorPositionId, pl3Code, keys);
    }

    /**
     * @param center toolkit Center
     * @return current org snapshot for that Center's source
     */
    public ActiveSnapshot requireOrg(String center) {
        if (myHrCenter(center)) {
            return myHr.requireOrg();
        }
        return timesheet.activeDaily(center);
    }

    /**
     * @param center toolkit Center
     * @return current Delivery HC snapshot for that Center's source
     */
    public ActiveSnapshot requireKpi(String center) {
        if (myHrCenter(center)) {
            return myHr.requireKpi();
        }
        return timesheet.activeMonthly(center);
    }

    /**
     * Positions on a Timesheet center's current Daily stay on Daily. Positions
     * anchored in a MyHR Center stay on MyHR. Unowned ids are dropped — never
     * fall through to the other source.
     */
    private SourceSplit split(Collection<String> positionIds) {
        List<String> ids = normalizeIds(positionIds);
        if (ids.isEmpty()) {
            return SourceSplit.EMPTY;
        }
        Set<String> onDaily = timesheetOwned(ids);
        List<String> timesheetIds = new ArrayList<>();
        List<String> myHrIds = new ArrayList<>();
        for (String id : ids) {
            if (onDaily.contains(id)) {
                timesheetIds.add(id);
            } else if (myHr.servesPosition(id)) {
                myHrIds.add(id);
            }
        }
        return new SourceSplit(List.copyOf(timesheetIds), List.copyOf(myHrIds));
    }

    private Set<String> timesheetOwned(List<String> positionIds) {
        if (positionIds == null || positionIds.isEmpty()) {
            return Set.of();
        }
        Set<String> owned = timesheet.dailyPositionIdsOutside(
                positionIds, centerSources.centersWith(CenterSource.MYHR_SKPI));
        return owned == null ? Set.of() : owned;
    }

    /**
     * Residual Daily person whose Center has already switched to MyHR — ignore Daily.
     */
    private boolean residualDailyInMyHrCenter(String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            return false;
        }
        Optional<OrgPerson> person = timesheet.findActivePerson(ccgid);
        if (person == null || person.isEmpty()) {
            return false;
        }
        return myHrCenter(person.get().getCenter());
    }

    private record SourceSplit(List<String> timesheetIds, List<String> myHrIds) {
        private static final SourceSplit EMPTY = new SourceSplit(List.of(), List.of());

        private boolean isEmpty() {
            return timesheetIds.isEmpty() && myHrIds.isEmpty();
        }
    }
}
