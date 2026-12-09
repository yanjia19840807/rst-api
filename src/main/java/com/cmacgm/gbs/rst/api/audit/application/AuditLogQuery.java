package com.cmacgm.gbs.rst.api.audit.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Validated filters for one audit page. A missing window is the last seven days ending at {@code now}.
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
    private static final int WINDOW_DAYS = 7;

    /**
     * @param from inclusive start, or null for seven days before {@code to}
     * @param to exclusive end, or null for {@code now}
     * @param entityType raw enum name, or blank
     * @param action raw enum name, or blank
     * @param person name or CCGID matched against actor and subject, or blank
     * @param page 1-based page
     * @param pageSize 10, 25, or 50; anything else becomes 10
     * @param now clock instant used when a bound is omitted
     * @return query
     */
    static AuditLogQuery resolve(
            Instant from,
            Instant to,
            String entityType,
            String action,
            String person,
            int page,
            int pageSize,
            Instant now) {
        Instant end = to == null ? now : to;
        Instant start = from == null ? end.minus(WINDOW_DAYS, ChronoUnit.DAYS) : from;
        if (start.isAfter(end)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "invalid-audit-range", "The end is before the start.");
        }
        String needle = person == null ? "" : person.trim();
        return new AuditLogQuery(
                start,
                end,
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
