package com.cmacgm.gbs.rst.api.audit.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;

import com.cmacgm.gbs.rst.api.audit.api.dto.AuditActorView;
import com.cmacgm.gbs.rst.api.audit.api.dto.AuditEventRow;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEvent;
import com.cmacgm.gbs.rst.api.audit.persistence.AuditEventRepository;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.delegation.persistence.DelegationRepository;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadRepository;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterLthRepository;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.supportcategory.persistence.SupportCategoryRepository;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.tms.persistence.TmsSessionRepository;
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
        Map<UUID, SourceSnapshot> runs = runs(result.getContent());
        AuditObjectLabels labels = labels(unnamed(result.getContent()), runs.values());
        return PageResponse.from(result, event -> row(event, labels, runs));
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

    private AuditEventRow row(AuditEvent event, AuditObjectLabels labels, Map<UUID, SourceSnapshot> runs) {
        return new AuditEventRow(
                event.getId(),
                event.getOccurredAt(),
                event.getEntityType().name(),
                event.getAction().name(),
                labels.label(event),
                actor(event),
                event.getEntityType() == AuditEntityType.TIMESHEET_SYNC
                        ? syncDetail(runs.get(event.getEntityId()))
                        : event.getDetail());
    }

    /**
     * A delegation event used to store the delegated seat as its subject. That reads as
     * "acting for the seat", but it was the signed-in user who granted or revoked it.
     */
    private static AuditActorView actor(AuditEvent event) {
        return event.getEntityType() == AuditEntityType.DELEGATION
                ? AuditActorView.self(event.getActorCcgid(), event.getActorName())
                : AuditActorView.from(event);
    }

    /** The event is written when the run starts, so its result is read from the run. */
    private static AuditDetail syncDetail(SourceSnapshot run) {
        if (run == null) {
            return null;
        }
        String result = switch (run.getStatus()) {
            case "ACTIVE", "ARCHIVED" -> run.getRowCount() == null
                    ? "Completed."
                    : "Completed, " + run.getRowCount() + " rows.";
            case "FAILED" -> run.getErrorMessage() == null || run.getErrorMessage().isBlank()
                    ? "Failed."
                    : "Failed: " + run.getErrorMessage();
            default -> "Not finished.";
        };
        return AuditDetail.ofNote(AuditObject.sourceName(run.getKind()) + ": " + result);
    }

    private AuditObjectLabels labels(
            Map<AuditEntityType, Set<UUID>> ids, Collection<SourceSnapshot> runs) {
        AuditObjectLabels labels = new AuditObjectLabels();
        runs.forEach(run -> labels.put(AuditObject.sync(run)));
        load(ids.get(AuditEntityType.TMS_SESSION), sessions::findAllById, AuditObject::session, labels);
        load(ids.get(AuditEntityType.EXERCISE), exercises::findAllById, AuditObject::exercise, labels);
        load(ids.get(AuditEntityType.TOOLKIT), toolkits::findAllById, AuditObject::toolkit, labels);
        load(ids.get(AuditEntityType.CENTER_LTH), centerLths::findByStableIdIn, AuditObject::centerLth, labels);
        load(
                ids.get(AuditEntityType.CENTER_DOMAIN_HEAD),
                domainHeads::findByStableIdIn,
                AuditObject::domainHead,
                labels);
        load(ids.get(AuditEntityType.SUPPORT_CATEGORY), categories::findAllById, AuditObject::category, labels);
        load(ids.get(AuditEntityType.DELEGATION), delegations::findAllById, AuditObject::delegation, labels);
        return labels;
    }

    private static <T> void load(
            Set<UUID> ids,
            Function<Set<UUID>, ? extends Iterable<T>> find,
            Function<T, AuditObject> describe,
            AuditObjectLabels labels) {
        if (ids != null) {
            find.apply(ids).forEach(row -> labels.put(describe.apply(row)));
        }
    }

    /** Only rows without a stored name need a lookup. */
    private static Map<AuditEntityType, Set<UUID>> unnamed(List<AuditEvent> rows) {
        Map<AuditEntityType, Set<UUID>> ids = new EnumMap<>(AuditEntityType.class);
        for (AuditEvent row : rows) {
            if (row.getObjectName() == null) {
                ids.computeIfAbsent(row.getEntityType(), type -> new HashSet<>()).add(row.getEntityId());
            }
        }
        return ids;
    }

    private Map<UUID, SourceSnapshot> runs(List<AuditEvent> rows) {
        Set<UUID> ids = rows.stream()
                .filter(row -> row.getEntityType() == AuditEntityType.TIMESHEET_SYNC)
                .map(AuditEvent::getEntityId)
                .collect(Collectors.toSet());
        return ids.isEmpty()
                ? Map.of()
                : snapshots.findAllById(ids).stream()
                        .collect(Collectors.toMap(SourceSnapshot::getId, Function.identity()));
    }
}
