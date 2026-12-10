package com.cmacgm.gbs.rst.api.audit.application;

import java.time.Instant;
import java.util.Locale;

import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Validated filters for one audit page. A missing bound stays open.
 */
record AuditLogQuery(
        Instant from,
        Instant to,
        AuditEntityType entityType,
        AuditAction action,
        String person,
        int page,
        int pageSize) {

    private static final int DEFAULT_PAGE_SIZE = 10;

    /**
     * @param from inclusive start, or null for no lower bound
     * @param to exclusive end, or null for no upper bound
     * @param entityType raw enum name, or blank
     * @param action raw enum name, or blank
     * @param person name or CCGID matched against actor and subject, or blank
     * @param page 1-based page
     * @param pageSize 10, 25, or 50; anything else becomes 10
     * @return query
     */
    static AuditLogQuery resolve(
            Instant from,
            Instant to,
            String entityType,
            String action,
            String person,
            int page,
            int pageSize) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "invalid-audit-range", "The end is before the start.");
        }
        String needle = person == null ? "" : person.trim();
        return new AuditLogQuery(
                from,
                to,
                parse(AuditEntityType.class, entityType, "invalid-audit-type", "Unknown audit type."),
                parse(AuditAction.class, action, "invalid-audit-action", "Unknown audit action."),
                needle.isEmpty() ? null : needle,
                Math.max(1, page),
                pageSize == 25 || pageSize == 50 ? pageSize : DEFAULT_PAGE_SIZE);
    }

    /**
     * @param raw user text
     * @return lowercase LIKE pattern with {@code %}, {@code _} and {@code \} escaped
     */
    String likePattern() {
        String escaped = person.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String raw, String code, String detail) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, code, detail);
        }
    }
}
