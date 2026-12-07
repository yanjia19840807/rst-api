package com.cmacgm.gbs.rst.api.toolkit.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.toolkit.domain.Toolkit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ToolkitRepository extends JpaRepository<Toolkit, UUID> {

    @EntityGraph(attributePaths = "subtasks")
    @Query("""
            select distinct toolkit
            from Toolkit toolkit, OrgPerson person, OrgSeat occupancy,
                 OrgPosition seat, OrgPositionParent edge, MonthlyScope scope,
                 SourceSnapshot daily, SourceSnapshot monthly
            where person.id.syncRunId = daily.id
              and occupancy.id.syncRunId = daily.id
              and occupancy.id.ccgid = person.id.ccgid
              and seat.id.syncRunId = daily.id
              and seat.id.positionId = occupancy.id.positionId
              and seat.id.roleType = occupancy.id.roleType
              and edge.id.syncRunId = daily.id
              and edge.id.positionId = seat.id.positionId
              and edge.id.roleType = seat.id.roleType
              and scope.id.syncRunId = monthly.id
              and daily.kind = 'DAILY'
              and daily.status = 'ACTIVE'
              and monthly.kind = 'MONTHLY'
              and monthly.status = 'ACTIVE'
              and upper(person.id.ccgid) = upper(:ccgid)
              and occupancy.id.roleType = 'AGENT'
              and edge.id.parentPositionId = toolkit.supervisorPositionId
              and scope.id.supervisorPositionId = edge.id.parentPositionId
              and scope.id.pl3Code = toolkit.primaryPl3Code
              and toolkit.deleted = false
            order by toolkit.createdAt desc, toolkit.id asc
            """)
    List<Toolkit> findAvailableToAgent(@Param("ccgid") String ccgid);

    /**
     * Active Toolkits whose Supervisor parent matches an AGENT position,
     * whether or not that position currently has an occupant.
     *
     * @param positionId covered or occupied AGENT position
     * @return toolkits
     */
    @EntityGraph(attributePaths = "subtasks")
    @Query("""
            select distinct toolkit
            from Toolkit toolkit, OrgPosition seat, OrgPositionParent edge,
                 MonthlyScope scope, SourceSnapshot daily, SourceSnapshot monthly
            where seat.id.syncRunId = daily.id
              and edge.id.syncRunId = daily.id
              and edge.id.positionId = seat.id.positionId
              and edge.id.roleType = seat.id.roleType
              and scope.id.syncRunId = monthly.id
              and daily.kind = 'DAILY'
              and daily.status = 'ACTIVE'
              and monthly.kind = 'MONTHLY'
              and monthly.status = 'ACTIVE'
              and seat.id.positionId = :positionId
              and seat.id.roleType = 'AGENT'
              and edge.id.parentPositionId = toolkit.supervisorPositionId
              and scope.id.supervisorPositionId = edge.id.parentPositionId
              and scope.id.pl3Code = toolkit.primaryPl3Code
              and toolkit.deleted = false
            order by toolkit.createdAt desc, toolkit.id asc
            """)
    List<Toolkit> findAvailableToAgentPosition(@Param("positionId") String positionId);

    /**
     * Toolkits an Agent can use when the Center reads MyHR seats and SKPI processes.
     * The Agent seat must report to the Toolkit's Supervisor position, and SKPI must
     * still contain that process for the Agent's Center.
     *
     * @param ccgid agent
     * @return toolkits
     */
    @EntityGraph(attributePaths = "subtasks")
    @Query("""
            select distinct toolkit
            from Toolkit toolkit, OrgPerson person, OrgSeat occupancy,
                 OrgPositionParent edge, ProcessScope process,
                 SourceSnapshot myhr, SourceSnapshot skpi, CenterSource source
            where person.id.syncRunId = myhr.id
              and occupancy.id.syncRunId = myhr.id
              and occupancy.id.ccgid = person.id.ccgid
              and edge.id.syncRunId = myhr.id
              and edge.id.positionId = occupancy.id.positionId
              and edge.id.roleType = occupancy.id.roleType
              and process.id.syncRunId = skpi.id
              and myhr.kind = 'MYHR'
              and myhr.status = 'ACTIVE'
              and skpi.kind = 'SHARED_KPI'
              and skpi.status = 'ACTIVE'
              and upper(person.id.ccgid) = upper(:ccgid)
              and occupancy.id.roleType = 'AGENT'
              and edge.id.roleType = 'AGENT'
              and edge.id.parentPositionId = toolkit.supervisorPositionId
              and process.id.center = toolkit.center
              and process.id.pl3Code = toolkit.primaryPl3Code
              and person.center = toolkit.center
              and source.center = toolkit.center
              and source.sourceMode = 'MYHR_SKPI'
              and toolkit.deleted = false
            order by toolkit.createdAt desc, toolkit.id asc
            """)
    List<Toolkit> findAvailableToMyHrAgent(@Param("ccgid") String ccgid);

    /**
     * Toolkits a covered MyHR Agent position can use. The position must be occupied
     * in the Toolkit Center, report to the Toolkit's Supervisor, and the process
     * must still be in SKPI.
     *
     * @param positionId covered AGENT position
     * @return toolkits
     */
    @EntityGraph(attributePaths = "subtasks")
    @Query("""
            select distinct toolkit
            from Toolkit toolkit, OrgPerson person, OrgSeat occupancy,
                 OrgPositionParent edge, ProcessScope process,
                 SourceSnapshot myhr, SourceSnapshot skpi, CenterSource source
            where person.id.syncRunId = myhr.id
              and occupancy.id.syncRunId = myhr.id
              and occupancy.id.ccgid = person.id.ccgid
              and edge.id.syncRunId = myhr.id
              and edge.id.positionId = occupancy.id.positionId
              and edge.id.roleType = occupancy.id.roleType
              and process.id.syncRunId = skpi.id
              and myhr.kind = 'MYHR'
              and myhr.status = 'ACTIVE'
              and skpi.kind = 'SHARED_KPI'
              and skpi.status = 'ACTIVE'
              and occupancy.id.positionId = :positionId
              and occupancy.id.roleType = 'AGENT'
              and edge.id.roleType = 'AGENT'
              and edge.id.parentPositionId = toolkit.supervisorPositionId
              and process.id.center = toolkit.center
              and process.id.pl3Code = toolkit.primaryPl3Code
              and person.center = toolkit.center
              and source.center = toolkit.center
              and source.sourceMode = 'MYHR_SKPI'
              and toolkit.deleted = false
            order by toolkit.createdAt desc, toolkit.id asc
            """)
    List<Toolkit> findAvailableToMyHrAgentPosition(@Param("positionId") String positionId);

    @EntityGraph(attributePaths = "subtasks")
    @Query("""
            select toolkit
            from Toolkit toolkit
            where toolkit.id = :id
              and toolkit.deleted = false
              and toolkit.enabled = true
            """)
    Optional<Toolkit> findActiveById(@Param("id") UUID id);

    @EntityGraph(attributePaths = "subtasks")
    @Query("""
            select toolkit
            from Toolkit toolkit
            where toolkit.id = :id
              and toolkit.deleted = false
            """)
    Optional<Toolkit> findExistingById(@Param("id") UUID id);

    @EntityGraph(attributePaths = "subtasks")
    List<Toolkit> findBySupervisorPositionIdAndDeletedFalseOrderByCreatedAtDesc(
            String supervisorPositionId);

    boolean existsBySupervisorPositionIdAndCenterAndDomainAndPl1AndPl2AndPrimaryPl3CodeAndDeletedFalse(
            String supervisorPositionId,
            String center,
            String domain,
            String pl1,
            String pl2,
            String primaryPl3Code);

    boolean existsBySupervisorPositionIdAndNameAndDeletedFalse(
            String supervisorPositionId, String name);

    boolean existsBySupervisorPositionIdAndNameAndIdNotAndDeletedFalse(
            String supervisorPositionId, String name, UUID id);
}
