package com.cmacgm.gbs.rst.api.timesheet.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence for Timesheet sync run headers.
 */
public interface SourceSnapshotRepository
        extends JpaRepository<SourceSnapshot, UUID>, JpaSpecificationExecutor<SourceSnapshot> {

    /**
     * Finds runs by kind and status. There may be one ACTIVE per Center.
     *
     * @param kind DAILY or MONTHLY
     * @param status status
     * @return matching runs
     */
    List<SourceSnapshot> findByKindAndStatus(String kind, String status);

    /**
     * Finds the run for one Center.
     *
     * @param kind DAILY or MONTHLY
     * @param status status
     * @param center GBS center
     * @return optional run
     */
    Optional<SourceSnapshot> findByKindAndStatusAndCenter(String kind, String status, String center);

    /**
     * Highest attempt for a kind, Center, and business date.
     *
     * @param kind DAILY or MONTHLY
     * @param center GBS center
     * @param syncDate business date
     * @return max attempt or null
     */
    @Query("""
            select max(r.attemptNo)
            from SourceSnapshot r
            where r.kind = :kind and r.center = :center and r.syncDate = :syncDate
            """)
    Short findMaxAttemptNo(
            @Param("kind") String kind, @Param("center") String center, @Param("syncDate") LocalDate syncDate);

    /**
     * Latest ACTIVE run for a SharePoint file identity.
     *
     * @param kind DAILY or MONTHLY
     * @param driveItemId Graph item id
     * @param etag Graph etag
     * @return optional ACTIVE run
     */
    Optional<SourceSnapshot> findByKindAndStatusAndSourceDriveItemIdAndSourceEtag(
            String kind, String status, String driveItemId, String etag);

    /**
     * Archives every other ACTIVE run of this kind and Center.
     *
     * @param kind DAILY or MONTHLY
     * @param center GBS center
     * @param runId run that will become ACTIVE
     * @param completedAt archive time when the previous row has none
     * @return archived rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update SourceSnapshot r
            set r.status = 'ARCHIVED',
                r.completedAt = coalesce(r.completedAt, :completedAt)
            where r.kind = :kind
              and r.center = :center
              and r.status = 'ACTIVE'
              and r.id <> :runId
            """)
    int archiveOtherActive(
            @Param("kind") String kind,
            @Param("center") String center,
            @Param("runId") UUID runId,
            @Param("completedAt") Instant completedAt);

    /**
     * Reads a run and locks it until the transaction ends, so it cannot be
     * replaced while it is being activated or marked failed.
     *
     * @param id run id
     * @return optional run
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from SourceSnapshot r where r.id = :id")
    Optional<SourceSnapshot> lockById(@Param("id") UUID id);

    /**
     * Fails every other unfinished run of the same source. A run left behind by a
     * restart is closed this way, and one that is still working stops before it activates.
     *
     * @param kind DAILY, MONTHLY, MYHR, or SHARED_KPI
     * @param center GBS center, blank for a global file
     * @param period SKPI period, blank for the other kinds
     * @param runId run that continues
     * @param errorCode stable code
     * @param errorMessage reason
     * @param completedAt failure time
     * @return replaced rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update SourceSnapshot r
            set r.status = 'FAILED',
                r.errorCode = :errorCode,
                r.errorMessage = :errorMessage,
                r.completedAt = :completedAt
            where r.kind = :kind
              and r.center = :center
              and coalesce(r.period, '') = :period
              and r.status = 'LOADING'
              and r.id <> :runId
            """)
    int failOtherLoading(
            @Param("kind") String kind,
            @Param("center") String center,
            @Param("period") String period,
            @Param("runId") UUID runId,
            @Param("errorCode") String errorCode,
            @Param("errorMessage") String errorMessage,
            @Param("completedAt") Instant completedAt);
}
