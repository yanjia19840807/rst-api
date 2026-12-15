package com.cmacgm.gbs.rst.api.timesheet.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.timesheet.domain.OrgSeat;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Daily occupancies.
 */
public interface OrgSeatRepository
        extends JpaRepository<OrgSeat, OrgSeat.Id> {

    /**
     * Occupancies for one ACTIVE Daily person.
     *
     * @param ccgid identity
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'DAILY'
              and r.status = 'ACTIVE'
              and upper(o.id.ccgid) = upper(:ccgid)
            """)
    List<OrgSeat> findActiveByCcgid(@Param("ccgid") String ccgid);

    /**
     * Occupancies for ACTIVE Daily people.
     *
     * @param ccgids identities
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'DAILY'
              and r.status = 'ACTIVE'
              and upper(o.id.ccgid) in :ccgids
            """)
    List<OrgSeat> findActiveByCcgidIn(@Param("ccgids") Collection<String> ccgids);

    /**
     * Occupancies of a position in the ACTIVE Daily snapshot.
     *
     * @param positionId Timesheet position
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'DAILY'
              and r.status = 'ACTIVE'
              and o.id.positionId = :positionId
            order by o.id.ccgid, o.id.roleType
            """)
    List<OrgSeat> findActiveByPositionId(@Param("positionId") String positionId);

    /**
     * Occupancies of the given positions.
     *
     * @param positionIds Timesheet positions
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'DAILY'
              and r.status = 'ACTIVE'
              and o.id.positionId in :positionIds
            order by o.id.positionId, o.id.ccgid, o.id.roleType
            """)
    List<OrgSeat> findActiveByPositionIdIn(
            @Param("positionIds") Collection<String> positionIds);

    /**
     * Position occupied by this person for a role.
     *
     * @param ccgid occupant
     * @param roleType AGENT / SUPERVISOR / SR_MANAGER
     * @return position id
     */
    @Query("""
            select o.id.positionId
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'DAILY'
              and r.status = 'ACTIVE'
              and upper(o.id.ccgid) = upper(:ccgid)
              and o.id.roleType = :roleType
            """)
    List<String> findActivePositionIdsByCcgidAndRole(
            @Param("ccgid") String ccgid, @Param("roleType") String roleType);

    /**
     * Seats in the ACTIVE MyHR snapshot for these people.
     *
     * @param ccgids identities
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'MYHR'
              and r.status = 'ACTIVE'
              and upper(o.id.ccgid) in :ccgids
            """)
    List<OrgSeat> findActiveMyHrByCcgidIn(@Param("ccgids") Collection<String> ccgids);

    /**
     * Seats of one position in the ACTIVE MyHR snapshot.
     *
     * @param positionId MyHR position code
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'MYHR'
              and r.status = 'ACTIVE'
              and o.id.positionId = :positionId
            order by o.id.roleType, o.id.ccgid
            """)
    List<OrgSeat> findActiveMyHrByPositionId(@Param("positionId") String positionId);

    /**
     * Seats of these positions in the ACTIVE MyHR snapshot.
     *
     * @param positionIds MyHR position codes
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'MYHR'
              and r.status = 'ACTIVE'
              and o.id.positionId in :positionIds
            order by o.id.positionId, o.id.roleType, o.id.ccgid
            """)
    List<OrgSeat> findActiveMyHrByPositionIdIn(
            @Param("positionIds") Collection<String> positionIds);

    /**
     * Positions this person holds for one role in the ACTIVE MyHR snapshot.
     *
     * @param ccgid identity
     * @param roleType AGENT, SUPERVISOR, or SR_MANAGER
     * @return position ids
     */
    @Query("""
            select distinct o.id.positionId
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'MYHR'
              and r.status = 'ACTIVE'
              and upper(o.id.ccgid) = upper(:ccgid)
              and o.id.roleType = :roleType
            order by o.id.positionId
            """)
    List<String> findActiveMyHrPositionIdsByCcgidAndRole(
            @Param("ccgid") String ccgid, @Param("roleType") String roleType);

    /**
     * Every position occupied by someone in this Center, any role.
     *
     * @param center GBS center
     * @return position ids
     */
    @Query("""
            select distinct o.id.positionId
            from OrgSeat o, OrgPerson p, SourceSnapshot r
            where o.id.syncRunId = r.id
              and p.id.syncRunId = r.id
              and o.id.ccgid = p.id.ccgid
              and r.kind = 'MYHR'
              and r.status = 'ACTIVE'
              and p.center = :center
            order by o.id.positionId
            """)
    List<String> findActiveMyHrPositionIdsByCenter(@Param("center") String center);

    /**
     * Whether this MyHR position is occupied in the Center.
     *
     * @param positionId MyHR position code
     * @param center GBS center
     * @return true when present
     */
    @Query("""
            select count(o) > 0
            from OrgSeat o, OrgPerson p, SourceSnapshot r
            where o.id.syncRunId = r.id
              and p.id.syncRunId = r.id
              and o.id.ccgid = p.id.ccgid
              and r.kind = 'MYHR'
              and r.status = 'ACTIVE'
              and p.center = :center
              and o.id.positionId = :positionId
            """)
    boolean existsActiveMyHrPositionInCenter(
            @Param("positionId") String positionId, @Param("center") String center);

    /**
     * Whether this position belongs to the Center.
     *
     * @param positionId Timesheet position
     * @param center GBS center
     * @return true when present
     */
    @Query("""
            select count(o) > 0
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'DAILY'
              and r.status = 'ACTIVE'
              and r.center = :center
              and o.id.positionId = :positionId
            """)
    boolean existsActivePositionInCenter(
            @Param("positionId") String positionId, @Param("center") String center);

    /**
     * ACTIVE Daily occupancies.
     *
     * @param center exact run center; blank matches all
     * @param q name / CCGID / position / role; blank matches all
     * @param pageable page
     * @return seats
     */
    @Query(
            value = """
                    select o.id.ccgid as ccgid,
                           p.name as name,
                           o.id.positionId as positionId,
                           o.id.roleType as roleType,
                           r.center as center
                    from OrgSeat o, OrgPerson p, SourceSnapshot r
                    where o.id.syncRunId = r.id
                      and p.id.syncRunId = r.id
                      and p.id.ccgid = o.id.ccgid
                      and r.kind = 'DAILY'
                      and r.status = 'ACTIVE'
                      and (:center = '' or r.center = :center)
                      and (:q = ''
                           or lower(p.name) like lower(concat('%', :q, '%'))
                           or lower(o.id.ccgid) like lower(concat('%', :q, '%'))
                           or lower(o.id.positionId) like lower(concat('%', :q, '%'))
                           or lower(o.id.roleType) like lower(concat('%', :q, '%')))
                    order by r.center, o.id.ccgid,
                             case o.id.roleType
                                 when 'AGENT' then 0
                                 when 'SUPERVISOR' then 1
                                 else 2
                             end
                    """,
            countQuery = """
                    select count(o)
                    from OrgSeat o, OrgPerson p, SourceSnapshot r
                    where o.id.syncRunId = r.id
                      and p.id.syncRunId = r.id
                      and p.id.ccgid = o.id.ccgid
                      and r.kind = 'DAILY'
                      and r.status = 'ACTIVE'
                      and (:center = '' or r.center = :center)
                      and (:q = ''
                           or lower(p.name) like lower(concat('%', :q, '%'))
                           or lower(o.id.ccgid) like lower(concat('%', :q, '%'))
                           or lower(o.id.positionId) like lower(concat('%', :q, '%'))
                           or lower(o.id.roleType) like lower(concat('%', :q, '%')))
                    """)
    Page<OccupancyRow> searchActive(
            @Param("center") String center, @Param("q") String q, Pageable pageable);

    /**
     * One occupancy with the person name and run Center.
     */
    interface OccupancyRow {
        String getCcgid();

        String getName();

        String getPositionId();

        String getRoleType();

        String getCenter();
    }

    /**
     * Seats in the ACTIVE MyHR snapshot for one center.
     *
     * @param center GBS center on the person
     * @param q name / CCGID / position / role; blank matches all
     * @param pageable page
     * @return seats
     */
    @Query(
            value = """
                    select o.id.ccgid as ccgid,
                           p.name as name,
                           o.id.positionId as positionId,
                           o.id.roleType as roleType,
                           p.center as center
                    from OrgSeat o, OrgPerson p, SourceSnapshot r
                    where o.id.syncRunId = r.id
                      and p.id.syncRunId = r.id
                      and p.id.ccgid = o.id.ccgid
                      and r.kind = 'MYHR'
                      and r.status = 'ACTIVE'
                      and p.center = :center
                      and (:q = ''
                           or lower(p.name) like lower(concat('%', :q, '%'))
                           or lower(o.id.ccgid) like lower(concat('%', :q, '%'))
                           or lower(o.id.positionId) like lower(concat('%', :q, '%'))
                           or lower(o.id.roleType) like lower(concat('%', :q, '%')))
                    order by o.id.ccgid,
                             case o.id.roleType
                                 when 'AGENT' then 0
                                 when 'SUPERVISOR' then 1
                                 else 2
                             end,
                             o.id.positionId
                    """,
            countQuery = """
                    select count(o)
                    from OrgSeat o, OrgPerson p, SourceSnapshot r
                    where o.id.syncRunId = r.id
                      and p.id.syncRunId = r.id
                      and p.id.ccgid = o.id.ccgid
                      and r.kind = 'MYHR'
                      and r.status = 'ACTIVE'
                      and p.center = :center
                      and (:q = ''
                           or lower(p.name) like lower(concat('%', :q, '%'))
                           or lower(o.id.ccgid) like lower(concat('%', :q, '%'))
                           or lower(o.id.positionId) like lower(concat('%', :q, '%'))
                           or lower(o.id.roleType) like lower(concat('%', :q, '%')))
                    """)
    Page<OccupancyRow> searchActiveMyHr(
            @Param("center") String center, @Param("q") String q, Pageable pageable);

    /**
     * Seats in the ACTIVE MyHR snapshot for the given people.
     *
     * @param ccgids identities
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o, SourceSnapshot r
            where o.id.syncRunId = r.id
              and r.kind = 'MYHR'
              and r.status = 'ACTIVE'
              and upper(o.id.ccgid) in :ccgids
            order by o.id.ccgid, o.id.roleType, o.id.positionId
            """)
    List<OrgSeat> findMyHrByCcgidIn(@Param("ccgids") Collection<String> ccgids);

    /**
     * Seats in the ACTIVE MyHR snapshot for one center and the given positions.
     *
     * @param center GBS center
     * @param positionIds positions
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o, OrgPerson p, SourceSnapshot r
            where o.id.syncRunId = r.id
              and p.id.syncRunId = r.id
              and p.id.ccgid = o.id.ccgid
              and r.kind = 'MYHR'
              and r.status = 'ACTIVE'
              and p.center = :center
              and o.id.positionId in :positionIds
            """)
    List<OrgSeat> findMyHrByPositionIdIn(
            @Param("center") String center, @Param("positionIds") Collection<String> positionIds);

    /**
     * Drops occupancy rows for other runs of this kind and Center.
     *
     * @param kind DAILY
     * @param center GBS center
     * @param keepRunId ACTIVE Daily run to keep
     * @return deleted rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from OrgSeat o
            where o.id.syncRunId in (
                select r.id from SourceSnapshot r
                where r.kind = :kind and r.center = :center and r.id <> :keepRunId
            )
            """)
    int deleteStaleForCenter(
            @Param("kind") String kind, @Param("center") String center, @Param("keepRunId") UUID keepRunId);

    /**
     * Removes Domain Head occupancies of people in this Center on one snapshot.
     * Center Role rewrites the rows that should remain.
     *
     * @param snapshotId active Daily or MyHR snapshot
     * @param center GBS center
     * @return deleted rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from OrgSeat o
            where o.id.syncRunId = :snapshotId
              and o.id.roleType = 'DOMAIN_HEAD'
              and o.id.ccgid in (
                  select p.id.ccgid from OrgPerson p
                  where p.id.syncRunId = :snapshotId and p.center = :center
              )
            """)
    int deleteDomainHeadSeatsForCenter(
            @Param("snapshotId") UUID snapshotId, @Param("center") String center);

    /**
     * Domain Head occupancies on one Daily snapshot, before they are merged
     * with Center Role.
     *
     * @param snapshotId Daily snapshot
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o
            where o.id.syncRunId = :snapshotId
              and o.id.roleType = 'DOMAIN_HEAD'
            order by o.id.positionId, o.id.ccgid
            """)
    List<OrgSeat> findDomainHeadBySnapshot(@Param("snapshotId") UUID snapshotId);

    /**
     * Removes every Domain Head occupancy on one Daily snapshot. The snapshot
     * belongs to one Center, including a Domain Head person whose center
     * column is empty.
     *
     * @param snapshotId Daily snapshot
     * @return deleted rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from OrgSeat o
            where o.id.syncRunId = :snapshotId
              and o.id.roleType = 'DOMAIN_HEAD'
            """)
    int deleteDomainHeadSeats(@Param("snapshotId") UUID snapshotId);

    /**
     * Local Transformation Head seats for this Center on one snapshot.
     * A Center has one configured position, so this is the single LTH row plus any
     * stale row still held by someone in the Center.
     *
     * @param snapshotId active Daily or MyHR snapshot
     * @param center GBS center
     * @param positionId configured LTH position
     * @return seats
     */
    @Query("""
            select o
            from OrgSeat o
            where o.id.syncRunId = :snapshotId
              and o.id.roleType = 'LOCAL_TRANSFORMATION_HEAD'
              and (
                  o.id.positionId = :positionId
                  or o.id.ccgid in (
                      select p.id.ccgid from OrgPerson p
                      where p.id.syncRunId = :snapshotId and p.center = :center
                  )
              )
            """)
    List<OrgSeat> findLthSeatsForCenter(
            @Param("snapshotId") UUID snapshotId,
            @Param("center") String center,
            @Param("positionId") String positionId);

    /**
     * Removes Local Transformation Head seats for this Center on one snapshot.
     *
     * @param snapshotId active Daily or MyHR snapshot
     * @param center GBS center
     * @param positionId configured LTH position
     * @return deleted rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from OrgSeat o
            where o.id.syncRunId = :snapshotId
              and o.id.roleType = 'LOCAL_TRANSFORMATION_HEAD'
              and (
                  o.id.positionId = :positionId
                  or o.id.ccgid in (
                      select p.id.ccgid from OrgPerson p
                      where p.id.syncRunId = :snapshotId and p.center = :center
                  )
              )
            """)
    int deleteLthSeatsForCenter(
            @Param("snapshotId") UUID snapshotId,
            @Param("center") String center,
            @Param("positionId") String positionId);

    /**
     * @param snapshotId snapshot
     * @return every seat on that snapshot
     */
    @Query("select o from OrgSeat o where o.id.syncRunId = :snapshotId")
    List<OrgSeat> findBySnapshotId(@Param("snapshotId") UUID snapshotId);
}
