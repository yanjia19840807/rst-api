package com.cmacgm.gbs.rst.api.audit.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.api.dto.AuditActorView;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEvent;
import com.cmacgm.gbs.rst.api.audit.persistence.AuditEventRepository;
import com.cmacgm.gbs.rst.api.delegation.application.PositionCoverage;
import com.cmacgm.gbs.rst.api.security.Handler;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes one audit event for a business change in the current transaction.
 */
@Service
public class AuditRecorder {

    private static final String SYSTEM = "SYSTEM";

    private final AuditEventRepository events;
    private final PositionCoverage coverage;
    private final WorkforceRead workforce;
    private final Clock clock;

    /**
     * @param events store
     * @param coverage covered position and subject person
     * @param timesheet display names
     * @param clock time
     */
    public AuditRecorder(
            AuditEventRepository events,
            PositionCoverage coverage,
            WorkforceRead workforce,
            Clock clock) {
        this.events = events;
        this.coverage = coverage;
        this.workforce = workforce;
        this.clock = clock;
    }

    /**
     * One event for a seat action. The subject is whoever holds the seat.
     *
     * @param object what was acted on, with its name now
     * @param action what happened
     * @param roleType seat role used to resolve the subject person
     * @param detail what changed, or null
     * @return saved event
     */
    @Transactional
    public AuditEvent record(AuditObject object, AuditAction action, String roleType, AuditDetail detail) {
        RstPrincipal principal = currentPrincipal();
        String actorCcgid = principal == null ? SYSTEM : principal.realCcgid();
        String actorName = principal == null ? SYSTEM : principal.actorDisplayName();
        String positionId = coverage.positionId(roleType);
        String subjectCcgid = principal == null
                ? actorCcgid
                : coverage.subjectCcgid(principal.ccgid(), roleType);
        return save(object, action, detail, subjectCcgid, null, actorCcgid, actorName, positionId);
    }

    /**
     * One event for the signed-in user. A delegate stays the actor; the covered
     * position and its occupant are stored on the event. No login means {@code SYSTEM}.
     *
     * @param object what was acted on, with its name now
     * @param action what happened
     * @param detail what changed, or null
     * @return saved event
     */
    @Transactional
    public AuditEvent recordCurrent(AuditObject object, AuditAction action, AuditDetail detail) {
        return recordCurrent(object, action, null, detail);
    }

    /**
     * Like {@link #recordCurrent(AuditObject, AuditAction, AuditDetail)} but pins the
     * business position, for example the position a delegation covers.
     *
     * @param object what was acted on, with its name now
     * @param action what happened
     * @param subjectPositionId business position; blank uses the position on the login
     * @param detail what changed, or null
     * @return saved event
     */
    @Transactional
    public AuditEvent recordCurrent(
            AuditObject object, AuditAction action, String subjectPositionId, AuditDetail detail) {
        RstPrincipal principal = currentPrincipal();
        String actorCcgid = principal == null ? SYSTEM : principal.realCcgid();
        String actorName = principal == null ? SYSTEM : principal.actorDisplayName();
        String positionId = hasText(subjectPositionId)
                ? subjectPositionId.trim()
                : principal == null ? null : principal.delegatedPositionId();
        String subjectCcgid = actorCcgid;
        if (principal != null && positionId != null) {
            var occupant = workforce.occupant(positionId);
            if (occupant != null
                    && occupant.ccgid() != null
                    && !occupant.ccgid().isBlank()
                    && !occupant.ccgid().equalsIgnoreCase(positionId)) {
                subjectCcgid = occupant.ccgid();
            }
        } else if (principal != null && principal.isDelegated()) {
            subjectCcgid = principal.ccgid();
        }
        return save(object, action, detail, subjectCcgid, null, actorCcgid, actorName, positionId);
    }

    /**
     * One event from an already resolved handler. The caller supplies the business
     * position, so a review step records the seat that was decided, not only the
     * position on the login.
     *
     * @param object what was acted on, with its name now
     * @param action what happened
     * @param handler subject plus optional delegate; null means {@code SYSTEM}
     * @param subjectPositionId covered position, or null
     * @param detail what changed, or null
     * @return saved event
     */
    @Transactional
    public AuditEvent recordHandler(
            AuditObject object,
            AuditAction action,
            Handler handler,
            String subjectPositionId,
            AuditDetail detail) {
        String subjectCcgid = handler == null || !hasText(handler.subjectCcgid())
                ? SYSTEM
                : handler.subjectCcgid().trim();
        String actorCcgid = handler != null && handler.hasActor()
                ? handler.actorCcgid().trim()
                : subjectCcgid;
        String actorName = handler == null
                ? SYSTEM
                : handler.hasActor() ? handler.actorName() : handler.subjectName();
        String subjectName = handler == null ? SYSTEM : handler.subjectName();
        return save(object, action, detail, subjectCcgid, subjectName, actorCcgid, actorName, subjectPositionId);
    }

    /**
     * One event for a sync or import run. The result is not known yet, so the audit
     * page reads it from the run. A scheduled run has no login and is {@code SYSTEM}.
     *
     * @param run sync run
     * @return saved event
     */
    @Transactional
    public AuditEvent recordSync(SourceSnapshot run) {
        return recordCurrent(AuditObject.sync(run), AuditAction.CREATE, null);
    }

    private AuditEvent save(
            AuditObject object,
            AuditAction action,
            AuditDetail detail,
            String subjectCcgid,
            String subjectName,
            String actorCcgid,
            String actorName,
            String positionId) {
        AuditEvent event = AuditEvent.record(
                object.type(),
                object.id(),
                action,
                subjectCcgid,
                displayName(subjectCcgid, subjectName),
                actorCcgid,
                displayName(actorCcgid, actorName),
                positionId,
                clock.instant());
        return events.save(event.describe(object.name(), detail));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * @param id latest event id
     * @return when that event happened, or null
     */
    @Transactional(readOnly = true)
    public Instant occurredAt(UUID id) {
        if (id == null) {
            return null;
        }
        return events.findById(id).map(AuditEvent::getOccurredAt).orElse(null);
    }

    /**
     * @param id latest event id
     * @return display label, or null
     */
    @Transactional(readOnly = true)
    public String label(UUID id) {
        if (id == null) {
            return null;
        }
        return events.findById(id).map(AuditEvent::processedByLabel).orElse(null);
    }

    /**
     * @param entityType aggregate
     * @param entityId business id
     * @return creator from the first CREATE event, or null
     */
    @Transactional(readOnly = true)
    public AuditActorView createdBy(AuditEntityType entityType, UUID entityId) {
        if (entityId == null) {
            return null;
        }
        return createdBy(entityType, List.of(entityId)).get(entityId);
    }

    /**
     * @param entityType aggregate
     * @param entityIds business ids
     * @return first CREATE actor per id
     */
    @Transactional(readOnly = true)
    public Map<UUID, AuditActorView> createdBy(AuditEntityType entityType, Collection<UUID> entityIds) {
        if (entityType == null || entityIds == null || entityIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = entityIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<AuditEvent> found = events.findByEntityTypeAndActionAndEntityIdIn(
                entityType, AuditAction.CREATE, ids);
        Map<UUID, AuditEvent> earliest = new HashMap<>();
        for (AuditEvent event : found) {
            AuditEvent current = earliest.get(event.getEntityId());
            if (current == null || event.getOccurredAt().isBefore(current.getOccurredAt())) {
                earliest.put(event.getEntityId(), event);
            }
        }
        Map<UUID, AuditActorView> result = new HashMap<>();
        Map<String, Optional<String>> liveNames = new HashMap<>();
        earliest.forEach((id, event) -> result.put(id, named(AuditActorView.from(event), liveNames)));
        return result;
    }

    /**
     * @param eventId stored event id
     * @return actor on that event, or null
     */
    @Transactional(readOnly = true)
    public AuditActorView actor(UUID eventId) {
        if (eventId == null) {
            return null;
        }
        return events.findById(eventId).map(event -> named(AuditActorView.from(event))).orElse(null);
    }

    /**
     * @param eventIds stored event ids
     * @return actor per event id
     */
    @Transactional(readOnly = true)
    public Map<UUID, AuditActorView> actors(Collection<UUID> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = eventIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<AuditEvent> found = events.findByIdIn(ids);
        Map<UUID, AuditActorView> result = new HashMap<>();
        Map<String, Optional<String>> liveNames = new HashMap<>();
        for (AuditEvent event : found) {
            result.put(event.getId(), named(AuditActorView.from(event), liveNames));
        }
        return result;
    }

    private AuditActorView named(AuditActorView view) {
        return named(view, new HashMap<>());
    }

    private AuditActorView named(AuditActorView view, Map<String, Optional<String>> liveNames) {
        if (view == null) {
            return null;
        }
        return new AuditActorView(
                view.actorCcgid(),
                displayName(view.actorCcgid(), view.actorName(), liveNames),
                view.subjectCcgid(),
                displayName(view.subjectCcgid(), view.subjectName(), liveNames),
                view.subjectPositionId(),
                view.delegated());
    }

    private String displayName(String ccgid, String fallback) {
        return displayName(ccgid, fallback, new HashMap<>());
    }

    /**
     * Live names are cached for the current batch. Export resolves the same
     * CCGID on every row, and each lookup hits the workforce snapshot.
     */
    private String displayName(String ccgid, String fallback, Map<String, Optional<String>> liveNames) {
        if (ccgid != null && !ccgid.isBlank()) {
            String key = ccgid.trim().toUpperCase(Locale.ROOT);
            Optional<String> live = liveNames.computeIfAbsent(key, ignored -> workforce.findDisplayName(ccgid));
            if (live.isPresent() && !live.get().isBlank()) {
                return live.get();
            }
        }
        if (fallback != null && !fallback.isBlank() && (ccgid == null || !fallback.equalsIgnoreCase(ccgid))) {
            return fallback;
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback;
        }
        return ccgid;
    }

    private static RstPrincipal currentPrincipal() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof RstPrincipal principal)) {
            return null;
        }
        return principal;
    }
}
