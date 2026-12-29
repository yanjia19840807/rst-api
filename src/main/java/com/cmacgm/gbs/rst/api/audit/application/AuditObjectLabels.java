package com.cmacgm.gbs.rst.api.audit.application;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.domain.AuditEvent;

/**
 * Object names for one page of audit rows. The name stored with the event wins. Older
 * rows have none and use the current name, then the stored position.
 */
final class AuditObjectLabels {

    private final Map<UUID, String> byEntityId = new HashMap<>();

    /**
     * @param object business row as it is now
     */
    void put(AuditObject object) {
        if (object.id() != null && object.name() != null && !object.name().isBlank()) {
            byEntityId.put(object.id(), object.name());
        }
    }

    /**
     * @param event audit row
     * @return stored name, current name, stored position, or null
     */
    String label(AuditEvent event) {
        if (event.getObjectName() != null) {
            return event.getObjectName();
        }
        String resolved = byEntityId.get(event.getEntityId());
        if (resolved != null) {
            return resolved;
        }
        String position = event.getSubjectPositionId();
        if (position != null && !position.isBlank()) {
            return "Position " + position;
        }
        return null;
    }
}
