package com.cmacgm.gbs.rst.api.sourcedata.persistence;

import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.sourcedata.application.SourceView;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterDeliveryHc;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.timesheet.domain.OrgPositionParent;
import com.cmacgm.gbs.rst.api.timesheet.domain.ProcessScope;
import com.cmacgm.gbs.rst.api.timesheet.domain.SupervisorDeliveryHc;
import com.cmacgm.gbs.rst.api.timesheet.domain.SupervisorProcess;
import com.cmacgm.gbs.rst.api.toolkit.domain.Toolkit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Reads both sources of one Center by snapshot id, for the switch preview only.
 * Business reads stay on the Center's current source and never use these queries.
 */
public interface SourceSwitchRepository extends Repository<CenterSource, String> {

    /**
     * @param snapshotId Daily or MyHR snapshot
     * @param center GBS center
     * @return people of that Center
     */
    @Query("""
            select new com.cmacgm.gbs.rst.api.sourcedata.application.SourceView$Person(p.id.ccgid, p.name)
            from OrgPerson p
            where p.id.syncRunId = :snapshotId and p.center = :center
            order by p.id.ccgid
            """)
    List<SourceView.Person> people(@Param("snapshotId") UUID snapshotId, @Param("center") String center);

    /**
     * Seats of every Center, because a manager may sit in another one.
     *
     * @param snapshotId Daily or MyHR snapshot
     * @return occupied seats
     */
    @Query("""
            select new com.cmacgm.gbs.rst.api.sourcedata.application.SourceView$Seat(
                o.id.ccgid, p.name, p.center, o.id.positionId, o.id.roleType)
            from OrgSeat o, OrgPerson p
            where o.id.syncRunId = :snapshotId
              and p.id.syncRunId = o.id.syncRunId
              and p.id.ccgid = o.id.ccgid
            order by o.id.positionId, o.id.ccgid
            """)
    List<SourceView.Seat> seats(@Param("snapshotId") UUID snapshotId);

    /**
     * Domain Heads the Daily file itself names. A switch keeps them, so they count even
     * when Center Roles does not list the position.
     *
     * @param snapshotId Daily snapshot
     * @return Domain Head seats of the file
     */
    @Query("""
            select new com.cmacgm.gbs.rst.api.sourcedata.application.SourceView$Seat(
                r.id.ccgid, p.name, p.center, r.id.positionId, 'DOMAIN_HEAD')
            from OrgReportedDomainHead r, OrgPerson p
            where r.id.syncRunId = :snapshotId
              and p.id.syncRunId = r.id.syncRunId
              and p.id.ccgid = r.id.ccgid
            order by r.id.positionId, r.id.ccgid
            """)
    List<SourceView.Seat> reportedDomainHeads(@Param("snapshotId") UUID snapshotId);

    /**
     * @param snapshotId Daily or MyHR snapshot
     * @return positions with the Center stored on them
     */
    @Query("""
            select new com.cmacgm.gbs.rst.api.sourcedata.application.SourceView$Position(
                p.id.positionId, p.id.roleType, p.center)
            from OrgPosition p
            where p.id.syncRunId = :snapshotId
            """)
    List<SourceView.Position> positions(@Param("snapshotId") UUID snapshotId);

    /**
     * @param snapshotId Daily or MyHR snapshot
     * @return reporting lines
     */
    @Query("select e from OrgPositionParent e where e.id.syncRunId = :snapshotId")
    List<OrgPositionParent> parents(@Param("snapshotId") UUID snapshotId);

    /**
     * @param snapshotId Monthly or SKPI snapshot
     * @param center GBS center
     * @return processes of that Center
     */
    @Query("select p from ProcessScope p where p.id.syncRunId = :snapshotId and p.id.center = :center")
    List<ProcessScope> processes(@Param("snapshotId") UUID snapshotId, @Param("center") String center);

    /**
     * @param snapshotId Monthly snapshot
     * @param center GBS center
     * @return processes each Supervisor position owns
     */
    @Query("select p from SupervisorProcess p where p.id.syncRunId = :snapshotId and p.id.center = :center")
    List<SupervisorProcess> supervisorProcesses(
            @Param("snapshotId") UUID snapshotId, @Param("center") String center);

    /**
     * @param snapshotId Monthly snapshot
     * @param center GBS center
     * @return Supervisor Delivery HC
     */
    @Query("select h from SupervisorDeliveryHc h where h.id.syncRunId = :snapshotId and h.id.center = :center")
    List<SupervisorDeliveryHc> supervisorHc(@Param("snapshotId") UUID snapshotId, @Param("center") String center);

    /**
     * @param snapshotId SKPI snapshot
     * @param center GBS center
     * @return Center Delivery HC
     */
    @Query("select h from CenterDeliveryHc h where h.id.syncRunId = :snapshotId and h.id.center = :center")
    List<CenterDeliveryHc> centerHc(@Param("snapshotId") UUID snapshotId, @Param("center") String center);

    /**
     * @param center GBS center
     * @return Toolkits that are not deleted, with their Shared KPI selections
     */
    @Query("""
            select distinct t from Toolkit t
            left join fetch t.sharedKpiSelections
            where t.center = :center and t.deleted = false
            """)
    List<Toolkit> toolkits(@Param("center") String center);

    /**
     * @param center GBS center
     * @return Exercises that are not deleted, with the frozen Toolkit
     */
    @Query("""
            select e from RstExercise e
            join fetch e.toolkitSnapshot s
            where e.deleted = false and s.center = :center
            """)
    List<RstExercise> exercises(@Param("center") String center);
}
