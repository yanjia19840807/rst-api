package com.cmacgm.gbs.rst.api.timesheet.persistence;

import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.timesheet.domain.OrgReportedDomainHead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Domain Head assignments taken from the Daily file.
 */
public interface OrgReportedDomainHeadRepository
        extends JpaRepository<OrgReportedDomainHead, OrgReportedDomainHead.Id> {

    /**
     * @param snapshotId Daily snapshot
     * @return file assignments
     */
    @Query("""
            select r
            from OrgReportedDomainHead r
            where r.id.syncRunId = :snapshotId
            order by r.id.positionId, r.id.ccgid
            """)
    List<OrgReportedDomainHead> findBySnapshotId(@Param("snapshotId") UUID snapshotId);

    /**
     * @param snapshotId Daily snapshot
     * @return deleted rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from OrgReportedDomainHead r where r.id.syncRunId = :snapshotId")
    int deleteBySnapshotId(@Param("snapshotId") UUID snapshotId);

    /**
     * Drops file assignments that belong to a Daily snapshot this Center no
     * longer keeps.
     *
     * @param kind DAILY
     * @param center GBS center
     * @param keepRunId active snapshot
     * @return deleted rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            delete from OrgReportedDomainHead r
            where r.id.syncRunId in (
                select s.id from SourceSnapshot s
                where s.kind = :kind and s.center = :center and s.id <> :keepRunId
            )
            """)
    int deleteStaleForCenter(
            @Param("kind") String kind,
            @Param("center") String center,
            @Param("keepRunId") UUID keepRunId);
}
