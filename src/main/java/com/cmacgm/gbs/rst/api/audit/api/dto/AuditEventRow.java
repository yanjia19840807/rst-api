package com.cmacgm.gbs.rst.api.audit.api.dto;

import java.time.Instant;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;

/**
 * One audit row for the admin browse page.
 *
 * @param id event id
 * @param occurredAt when it was recorded
 * @param entityType aggregate name
 * @param action action name
 * @param objectLabel name at the time; for older rows the current name, the stored position, or null
 * @param actor who the row belongs to and who clicked
 * @param detail what changed, or null for older rows and actions that change no field
 */
public record AuditEventRow(
        UUID id,
        Instant occurredAt,
        String entityType,
        String action,
        String objectLabel,
        AuditActorView actor,
        AuditDetail detail) {
}
