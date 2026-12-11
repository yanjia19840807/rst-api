package com.cmacgm.gbs.rst.api.tms.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.tms.domain.TmsSession;
import com.cmacgm.gbs.rst.api.tms.domain.TmsSessionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TmsSessionRepository
        extends JpaRepository<TmsSession, UUID>, JpaSpecificationExecutor<TmsSession> {

    boolean existsByAgentCcgidAndStatusIn(String agentCcgid, Collection<TmsSessionStatus> statuses);

    boolean existsByToolkit_Id(UUID toolkitId);

    long countByToolkit_IdAndStatus(UUID toolkitId, TmsSessionStatus status);

    long countByToolkit_IdAndEnabled(UUID toolkitId, boolean enabled);

    long countByToolkitSubtask_IdAndStatus(UUID toolkitSubtaskId, TmsSessionStatus status);

    long countByToolkitSubtask_IdAndEnabled(UUID toolkitSubtaskId, boolean enabled);

    List<TmsSession> findByToolkit_Id(UUID toolkitId);

    List<TmsSession> findByToolkitSubtask_Id(UUID toolkitSubtaskId);

    @EntityGraph(attributePaths = {"toolkit", "toolkitSubtask"})
    List<TmsSession> findByToolkit_IdAndStatusOrderByStartedAtAsc(
            UUID toolkitId, TmsSessionStatus status);

    @EntityGraph(attributePaths = {"toolkit", "toolkitSubtask"})
    Page<TmsSession> findAll(Specification<TmsSession> spec, Pageable pageable);

    /**
     * No collection fetch. {@code findFirst} limits the query, and pairing that limit
     * with a collection entity graph makes Hibernate lose the toolkit table group.
     * Reading shared KPI afterwards then fails with a subselect {@code ownerTableGroup} NPE.
     */
    @EntityGraph(attributePaths = {"toolkit", "toolkitSubtask"})
    Optional<TmsSession> findFirstByAgentCcgidAndStatusIn(
            String agentCcgid, Collection<TmsSessionStatus> statuses);

    /**
     * A session started before seats were stored. {@code position_id} is null,
     * so the per-seat running index does not see it.
     *
     * @param agentCcgid owner
     * @param statuses wanted statuses
     * @return one matching session
     */
    @EntityGraph(attributePaths = {"toolkit", "toolkitSubtask"})
    Optional<TmsSession> findFirstByAgentCcgidAndPositionIdIsNullAndStatusIn(
            String agentCcgid, Collection<TmsSessionStatus> statuses);

    @EntityGraph(attributePaths = {"toolkit", "toolkitSubtask", "pauseIntervals"})
    Optional<TmsSession> findBySessionNoAndAgentCcgid(String sessionNo, String agentCcgid);

    boolean existsByPositionIdAndStatusIn(String positionId, Collection<TmsSessionStatus> statuses);

    @EntityGraph(attributePaths = {"toolkit", "toolkitSubtask"})
    Optional<TmsSession> findFirstByPositionIdAndStatusIn(
            String positionId, Collection<TmsSessionStatus> statuses);

    /**
     * Session number only. Loading the entity here would use the limited
     * {@code findFirst} query, and mapping that entity throws when shared KPI is read.
     */
    @Query("""
            select session.sessionNo
            from TmsSession session
            where session.positionId = :positionId
              and session.status in :statuses
            order by session.startedAt desc
            """)
    List<String> findSessionNosByPositionIdAndStatusIn(
            @Param("positionId") String positionId,
            @Param("statuses") Collection<TmsSessionStatus> statuses,
            Pageable pageable);

    @Query("""
            select session.sessionNo
            from TmsSession session
            where session.agentCcgid = :agentCcgid
              and session.status in :statuses
            order by session.startedAt desc
            """)
    List<String> findSessionNosByAgentCcgidAndStatusIn(
            @Param("agentCcgid") String agentCcgid,
            @Param("statuses") Collection<TmsSessionStatus> statuses,
            Pageable pageable);

    @EntityGraph(attributePaths = {"toolkit", "toolkitSubtask", "pauseIntervals"})
    Optional<TmsSession> findBySessionNo(String sessionNo);

    long countByAgentCcgidAndStatusAndEnabledTrueAndEndedAtGreaterThanEqualAndEndedAtLessThan(
            String agentCcgid,
            TmsSessionStatus status,
            Instant from,
            Instant to);

    long countByAgentCcgidAndStatus(String agentCcgid, TmsSessionStatus status);

    @Query("""
            select distinct session.agentCcgid
            from TmsSession session
            where session.toolkit.id in :toolkitIds
              and session.status = :status
            order by session.agentCcgid
            """)
    List<String> findDistinctAgentCcgids(
            @Param("toolkitIds") Collection<UUID> toolkitIds,
            @Param("status") TmsSessionStatus status);

    @Query("""
            select sum(session.processedVolume)
            from TmsSession session
            where session.agentCcgid = :agentCcgid
              and session.status = :status
              and session.enabled = true
              and session.endedAt >= :from
              and session.endedAt < :to
            """)
    BigDecimal sumVolume(
            @Param("agentCcgid") String agentCcgid,
            @Param("status") TmsSessionStatus status,
            @Param("from") Instant from,
            @Param("to") Instant to);
}
