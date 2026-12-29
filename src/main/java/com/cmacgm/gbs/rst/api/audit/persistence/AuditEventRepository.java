package com.cmacgm.gbs.rst.api.audit.persistence;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Append-only audit events.
 */
public interface AuditEventRepository extends JpaRepository<AuditEvent, UUID>, JpaSpecificationExecutor<AuditEvent> {

    /**
     * @param from inclusive start
     * @return when each event since then happened
     */
    @Query("select e.occurredAt from AuditEvent e where e.occurredAt >= :from")
    List<Instant> findOccurredAtSince(@Param("from") Instant from);

    /**
     * @param ids event ids
     * @return matching rows
     */
    List<AuditEvent> findByIdIn(Collection<UUID> ids);

    /**
     * @param entityType aggregate
     * @param action recorded action
     * @param entityIds business ids
     * @return matching rows
     */
    List<AuditEvent> findByEntityTypeAndActionAndEntityIdIn(
            AuditEntityType entityType, AuditAction action, Collection<UUID> entityIds);
}
