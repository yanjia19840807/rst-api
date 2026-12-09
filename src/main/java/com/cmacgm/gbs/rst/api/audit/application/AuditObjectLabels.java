package com.cmacgm.gbs.rst.api.audit.application;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.audit.domain.AuditEvent;

/**
 * Object names for one page of audit rows. A missing business row falls back to the stored position.
 */
final class AuditObjectLabels {

    private final Map<UUID, String> byEntityId = new HashMap<>();

    /**
     * @param entityId business id
     * @param label display text
     */
    void put(UUID entityId, String label) {
        if (entityId != null && label != null && !label.isBlank()) {
            byEntityId.put(entityId, label);
        }
    }

    /**
     * @param event audit row
     * @return current object name, stored position, or null
     */
    String label(AuditEvent event) {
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

    /**
     * @param parts name pieces
     * @return pieces joined with a middle dot, skipping blanks
     */
    static String join(String... parts) {
        return Arrays.stream(parts)
                .filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining(" · "));
    }
}
