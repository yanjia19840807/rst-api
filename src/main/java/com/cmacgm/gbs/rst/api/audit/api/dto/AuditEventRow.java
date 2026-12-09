package com.cmacgm.gbs.rst.api.audit.api.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * One audit row for the admin browse page.
 *
 * @param id event id
 * @param occurredAt when it was recorded
 * @param entityType aggregate name
 * @param action action name
 * @param objectLabel current object name, stored position, or null when neither remains
 * @param actor who the row belongs to and who clicked
 */
public record AuditEventRow(
        UUID id,
        Instant occurredAt,
        String entityType,
        String action,
        String objectLabel,
        AuditActorView actor) {
}
