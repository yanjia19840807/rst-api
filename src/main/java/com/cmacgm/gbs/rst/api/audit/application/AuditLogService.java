package com.cmacgm.gbs.rst.api.audit.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;

import com.cmacgm.gbs.rst.api.audit.api.dto.AuditActorView;
import com.cmacgm.gbs.rst.api.audit.api.dto.AuditEventRow;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEvent;
import com.cmacgm.gbs.rst.api.audit.persistence.AuditEventRepository;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.delegation.domain.Delegation;
import com.cmacgm.gbs.rst.api.delegation.persistence.DelegationRepository;
import com.cmacgm.gbs.rst.api.domainhead.domain.CenterDomainHead;
import com.cmacgm.gbs.rst.api.domainhead.domain.CenterLth;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadRepository;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterLthRepository;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.supportcategory.domain.SupportCategory;
import com.cmacgm.gbs.rst.api.supportcategory.persistence.SupportCategoryRepository;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.tms.domain.TmsSession;
import com.cmacgm.gbs.rst.api.tms.persistence.TmsSessionRepository;
import com.cmacgm.gbs.rst.api.toolkit.domain.Toolkit;
import com.cmacgm.gbs.rst.api.toolkit.persistence.ToolkitRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only audit browse for administrators.
 */
@Service
public class AuditLogService {

    private final AuditEventRepository events;
    private final TmsSessionRepository sessions;
    private final RstExerciseRepository exercises;
    private final ToolkitRepository toolkits;
    private final SourceSnapshotRepository snapshots;
    private final CenterLthRepository centerLths;
    private final CenterDomainHeadRepository domainHeads;
    private final SupportCategoryRepository categories;
    private final DelegationRepository delegations;

    /**
     * @param events audit rows
     * @param sessions TMS sessions
     * @param exercises exercises
     * @param toolkits toolkits
     * @param snapshots timesheet sync files
     * @param centerLths center LTH seats
     * @param domainHeads domain head seats
     * @param categories support categories
     * @param delegations delegations
     */
    public AuditLogService(
            AuditEventRepository events,
            TmsSessionRepository sessions,
            RstExerciseRepository exercises,
            ToolkitRepository toolkits,
            SourceSnapshotRepository snapshots,
            CenterLthRepository centerLths,
            CenterDomainHeadRepository domainHeads,
            SupportCategoryRepository categories,
            DelegationRepository delegations) {
        this.events = events;
        this.sessions = sessions;
        this.exercises = exercises;
        this.toolkits = toolkits;
        this.snapshots = snapshots;
        this.centerLths = centerLths;
        this.domainHeads = domainHeads;
        this.categories = categories;
        this.delegations = delegations;
    }

    /**
     * Newest first. A missing bound stays open.
     *
     * @param from inclusive start, or null for no lower bound
     * @param to exclusive end, or null for no upper bound
     * @param entityType raw type, or blank
     * @param action raw action, or blank
     * @param person name or CCGID
     * @param page 1-based page
     * @param pageSize 10, 25, or 50
     * @return one page
     */
    @Transactional(readOnly = true)
    public PageResponse<AuditEventRow> search(
            Instant from,
            Instant to,
            String entityType,
            String action,
            String person,
            int page,
            int pageSize) {
        AuditLogQuery query = AuditLogQuery.resolve(
                from, to, entityType, action, person, page, pageSize);
        Page<AuditEvent> result = events.findAll(matching(query), PageRequest.of(
                query.page() - 1,
                query.pageSize(),
                Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"))));
        AuditObjectLabels labels = labels(result.getContent());
        return PageResponse.from(result, event -> new AuditEventRow(
                event.getId(),
                event.getOccurredAt(),
                event.getEntityType().name(),
                event.getAction().name(),
                labels.label(event),
                AuditActorView.from(event)));
    }

    private Specification<AuditEvent> matching(AuditLogQuery query) {
        return (root, criteria, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (query.from() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), query.from()));
            }
            if (query.to() != null) {
                predicates.add(cb.lessThan(root.get("occurredAt"), query.to()));
            }
            if (query.entityType() != null) {
                predicates.add(cb.equal(root.get("entityType"), query.entityType()));
            }
            if (query.action() != null) {
                predicates.add(cb.equal(root.get("action"), query.action()));
            }
            if (query.person() != null) {
                String pattern = query.likePattern();
                predicates.add(cb.or(
                        like(cb, root.get("actorName"), pattern),
                        like(cb, root.get("actorCcgid"), pattern),
                        like(cb, root.get("subjectName"), pattern),
                        like(cb, root.get("subjectCcgid"), pattern)));
            }
            if (predicates.isEmpty()) {
                return cb.conjunction();
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static Predicate like(CriteriaBuilder cb, Path<String> path, String pattern) {
        return cb.like(cb.lower(path), pattern, '\\');
    }

    private AuditObjectLabels labels(List<AuditEvent> rows) {
        Map<AuditEntityType, List<UUID>> ids = new EnumMap<>(AuditEntityType.class);
        for (AuditEvent row : rows) {
            ids.computeIfAbsent(row.getEntityType(), type -> new ArrayList<>()).add(row.getEntityId());
        }
        AuditObjectLabels labels = new AuditObjectLabels();
        sessions(ids.get(AuditEntityType.TMS_SESSION), labels);
        exercises(ids.get(AuditEntityType.EXERCISE), labels);
        toolkits(ids.get(AuditEntityType.TOOLKIT), labels);
        snapshots(ids.get(AuditEntityType.TIMESHEET_SYNC), labels);
        centerLths(ids.get(AuditEntityType.CENTER_LTH), labels);
        domainHeads(ids.get(AuditEntityType.CENTER_DOMAIN_HEAD), labels);
        categories(ids.get(AuditEntityType.SUPPORT_CATEGORY), labels);
        delegations(ids.get(AuditEntityType.DELEGATION), labels);
        return labels;
    }

    private void sessions(Collection<UUID> ids, AuditObjectLabels labels) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (TmsSession session : sessions.findAllById(ids)) {
            labels.put(session.getId(), AuditObjectLabels.join(session.getSessionNo(), toolkitName(session)));
        }
    }

    private static String toolkitName(TmsSession session) {
        try {
            Toolkit toolkit = session.getToolkit();
            return toolkit == null ? null : toolkit.getName();
        } catch (EntityNotFoundException ex) {
            return null;
        }
    }

    private void exercises(Collection<UUID> ids, AuditObjectLabels labels) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (RstExercise exercise : exercises.findAllById(ids)) {
            labels.put(exercise.getId(), exercise.getExerciseCode());
        }
    }

    private void toolkits(Collection<UUID> ids, AuditObjectLabels labels) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (Toolkit toolkit : toolkits.findAllById(ids)) {
            labels.put(toolkit.getId(), toolkit.getName());
        }
    }

    private void snapshots(Collection<UUID> ids, AuditObjectLabels labels) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (SourceSnapshot snapshot : snapshots.findAllById(ids)) {
            String file = snapshot.getSourceFileName();
            String label = file != null && !file.isBlank()
                    ? file
                    : AuditObjectLabels.join(snapshot.getCenter(), snapshot.getKind());
            labels.put(snapshot.getId(), label);
        }
    }

    private void centerLths(Collection<UUID> ids, AuditObjectLabels labels) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (CenterLth row : centerLths.findByStableIdIn(ids)) {
            labels.put(row.getId(), row.getCenter());
        }
    }

    private void domainHeads(Collection<UUID> ids, AuditObjectLabels labels) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (CenterDomainHead row : domainHeads.findByStableIdIn(ids)) {
            labels.put(row.getId(), AuditObjectLabels.join(row.getCenter(), row.getDomain()));
        }
    }

    private void categories(Collection<UUID> ids, AuditObjectLabels labels) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (SupportCategory category : categories.findAllById(ids)) {
            labels.put(category.getId(), category.getName());
        }
    }

    private void delegations(Collection<UUID> ids, AuditObjectLabels labels) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (Delegation delegation : delegations.findAllById(ids)) {
            labels.put(
                    delegation.getId(),
                    AuditObjectLabels.join(delegation.getSubjectPositionId(), delegation.getDelegateName()));
        }
    }
}
