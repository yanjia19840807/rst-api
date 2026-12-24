package com.cmacgm.gbs.rst.api.exercise.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence for Exercise aggregates with snapshot graphs.
 */
public interface RstExerciseRepository extends JpaRepository<RstExercise, UUID> {

    /**
     * Finds a non-deleted Exercise owned by a Supervisor.
     * Loads Toolkit snapshot only; Subtasks / Shared KPI lines are fetched lazily in-transaction
     * to avoid Hibernate {@code MultipleBagFetchException}.
     *
     * @param id Exercise id
     * @param ownerCcgid owner Supervisor ccgid
     * @return optional Exercise
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot"})
    Optional<RstExercise> findByIdAndOwnerCcgidAndDeletedFalse(UUID id, String ownerCcgid);

    /**
     * Finds a non-deleted Exercise by id (owner or approver read path).
     *
     * @param id Exercise id
     * @return optional Exercise
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot"})
    Optional<RstExercise> findByIdAndDeletedFalse(UUID id);

    /**
     * Lists non-deleted Exercises for a Supervisor, newest created first.
     *
     * @param ownerCcgid owner Supervisor ccgid
     * @return exercises
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot"})
    List<RstExercise> findByOwnerCcgidAndDeletedFalseOrderByCreatedAtDescIdAsc(String ownerCcgid);

    /**
     * Lists non-deleted Exercises whose frozen Toolkit belongs to a Supervisor position.
     *
     * @param supervisorPositionId Supervisor position
     * @return exercises
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot"})
    @Query("""
            select e from RstExercise e
            join e.toolkitSnapshot s
            where e.deleted = false
              and s.supervisorPositionId = :supervisorPositionId
            order by e.createdAt desc, e.id asc
            """)
    List<RstExercise> findBySupervisorPositionIdAndDeletedFalseOrderByCreatedAtDescIdAsc(
            @Param("supervisorPositionId") String supervisorPositionId);

    /**
     * Returns whether any Exercise references the Toolkit.
     *
     * @param toolkitId Toolkit id
     * @return true when referenced
     */
    boolean existsByToolkitId(UUID toolkitId);

    /**
     * Lists non-deleted Exercises for one Toolkit owned by a Supervisor, newest first.
     *
     * @param toolkitId Toolkit id
     * @param ownerCcgid owner Supervisor ccgid
     * @return exercises
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot"})
    List<RstExercise> findByToolkitIdAndOwnerCcgidAndDeletedFalseOrderByCreatedAtDescIdAsc(
            UUID toolkitId, String ownerCcgid);

    /**
     * APPROVED Exercises for RST Repository, with Toolkit snapshot and Shared KPI lines.
     *
     * @return approved exercises
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot", "sharedKpiLines"})
    @Query("""
            select e from RstExercise e
            where e.deleted = false
              and exists (
                  select 1 from ProcessInstance w
                  join w.tasks t
                  where w.exerciseId = e.id
                    and w.status = com.cmacgm.gbs.rst.api.workflow.domain.ProcessStatus.FINISHED
                    and t.node = com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.LOCAL_TRANSFORMATION_HEAD
                    and t.status = com.cmacgm.gbs.rst.api.workflow.domain.TaskStatus.APPROVED
              )
            order by e.submittedAt desc, e.exerciseCode asc, e.id asc
            """)
    List<RstExercise> findApprovedRepositoryExercises();

    /**
     * One APPROVED Exercise for RST Repository Toolkit Info.
     * Loads Toolkit snapshot only; Subtasks / Shared KPI lines are fetched lazily.
     *
     * @param id Exercise id
     * @return approved exercise, or empty
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot"})
    @Query("""
            select e from RstExercise e
            where e.id = :id
              and e.deleted = false
              and exists (
                  select 1 from ProcessInstance w
                  join w.tasks t
                  where w.exerciseId = e.id
                    and w.status = com.cmacgm.gbs.rst.api.workflow.domain.ProcessStatus.FINISHED
                    and t.node = com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.LOCAL_TRANSFORMATION_HEAD
                    and t.status = com.cmacgm.gbs.rst.api.workflow.domain.TaskStatus.APPROVED
              )
            """)
    Optional<RstExercise> findApprovedRepositoryExerciseById(UUID id);

    /**
     * APPROVED Exercises for Support Repository, with Toolkit snapshot and Shared KPI lines.
     *
     * @return approved exercises
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot", "sharedKpiLines"})
    @Query("""
            select e from RstExercise e
            where e.deleted = false
              and exists (
                  select 1 from ProcessInstance w
                  join w.tasks t
                  where w.exerciseId = e.id
                    and w.status = com.cmacgm.gbs.rst.api.workflow.domain.ProcessStatus.FINISHED
                    and t.node = com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.LOCAL_TRANSFORMATION_HEAD
                    and t.status = com.cmacgm.gbs.rst.api.workflow.domain.TaskStatus.APPROVED
              )
            order by e.validatedAt desc, e.exerciseCode asc, e.id asc
            """)
    List<RstExercise> findApprovedSupportRepositoryExercises();

    /**
     * Processes waiting on a reviewer, with Toolkit snapshot and Shared KPI lines.
     *
     * @return in-review exercises
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot", "sharedKpiLines"})
    @Query("""
            select e from RstExercise e
            where e.deleted = false
              and exists (
                  select 1 from ProcessInstance w
                  join w.tasks t
                  where w.exerciseId = e.id
                    and t.status = com.cmacgm.gbs.rst.api.workflow.domain.TaskStatus.PENDING
                    and t.node in (
                        com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.SR_MANAGER,
                        com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.DOMAIN_HEAD,
                        com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.LOCAL_TRANSFORMATION_HEAD
                    )
              )
            order by e.submittedAt desc, e.exerciseCode asc, e.id asc
            """)
    List<RstExercise> findUnderReviewValidationExercises();

    /**
     * One UNDER_REVIEW Exercise for Validation Workflow Toolkit Info.
     * Loads Toolkit snapshot only; Subtasks / Shared KPI lines are fetched lazily.
     *
     * @param id Exercise id
     * @return under-review exercise, or empty
     */
    @EntityGraph(attributePaths = {"toolkitSnapshot"})
    @Query("""
            select e from RstExercise e
            where e.id = :id
              and e.deleted = false
              and exists (
                  select 1 from ProcessInstance w
                  join w.tasks t
                  where w.exerciseId = e.id
                    and t.status = com.cmacgm.gbs.rst.api.workflow.domain.TaskStatus.PENDING
                    and t.node in (
                        com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.SR_MANAGER,
                        com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.DOMAIN_HEAD,
                        com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.LOCAL_TRANSFORMATION_HEAD
                    )
              )
            """)
    Optional<RstExercise> findUnderReviewValidationExerciseById(UUID id);

    /**
     * Counts Exercises whose process is waiting on a reviewer.
     *
     * @return under-review count
     */
    @Query("""
            select count(e) from RstExercise e
            where e.deleted = false
              and exists (
                  select 1 from ProcessInstance w
                  join w.tasks t
                  where w.exerciseId = e.id
                    and t.status = com.cmacgm.gbs.rst.api.workflow.domain.TaskStatus.PENDING
                    and t.node in (
                        com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.SR_MANAGER,
                        com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.DOMAIN_HEAD,
                        com.cmacgm.gbs.rst.api.workflow.domain.TaskNode.LOCAL_TRANSFORMATION_HEAD
                    )
              )
            """)
    long countUnderReview();
}
