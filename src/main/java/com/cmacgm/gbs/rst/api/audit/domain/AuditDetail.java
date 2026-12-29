package com.cmacgm.gbs.rst.api.audit.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What one audited action changed, stored in {@code audit_event.detail}.
 *
 * @param changes changed fields
 * @param note one sentence for what is not a single field, or null
 */
public record AuditDetail(List<Change> changes, String note) {

    private static final int MAX_TEXT = 1000;
    private static final int MAX_ITEMS = 20;

    public AuditDetail {
        changes = changes == null ? List.of() : List.copyOf(changes);
    }

    /**
     * @param field what changed
     * @param from previous value, or null when there was none
     * @param to new value, or null when it was removed
     */
    public record Change(String field, String from, String to) {
    }

    /**
     * @param note what happened
     * @return detail, or null when the text is blank
     */
    public static AuditDetail ofNote(String note) {
        return builder().note(note).build();
    }

    /**
     * @return empty builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Collects changes. Equal values are skipped, so an unchanged save builds null.
     */
    public static final class Builder {

        private final List<Change> changes = new ArrayList<>();
        private String note;

        private Builder() {
        }

        /**
         * @param field what may have changed
         * @param from previous value
         * @param to new value
         * @return this
         */
        public Builder change(String field, Object from, Object to) {
            String before = text(from);
            String after = text(to);
            if (!Objects.equals(before, after)) {
                changes.add(new Change(field, before, after));
            }
            return this;
        }

        /**
         * Compares two sets by member, so a long list shows only what moved.
         *
         * @param field name of the list
         * @param before previous members
         * @param after new members
         * @return this
         */
        public Builder members(String field, Collection<String> before, Collection<String> after) {
            Set<String> removed = new LinkedHashSet<>(before);
            removed.removeAll(after);
            Set<String> added = new LinkedHashSet<>(after);
            added.removeAll(before);
            change(field + " added", null, list(added));
            change(field + " removed", list(removed), null);
            return this;
        }

        /**
         * @param text sentence; blank is ignored, a second one is appended
         * @return this
         */
        public Builder note(String text) {
            String value = text(text);
            if (value != null) {
                note = note == null ? value : note + " " + value;
            }
            return this;
        }

        /**
         * @return detail, or null when nothing changed
         */
        public AuditDetail build() {
            return changes.isEmpty() && note == null ? null : new AuditDetail(changes, note);
        }
    }

    /**
     * @param values members
     * @return comma separated text with a count for the rest, or null when empty
     */
    public static String list(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        String shown = String.join(", ", values.stream().limit(MAX_ITEMS).toList());
        return values.size() > MAX_ITEMS ? shown + " and " + (values.size() - MAX_ITEMS) + " more" : shown;
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = switch (value) {
            case BigDecimal number -> number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
            case Boolean flag -> flag ? "Yes" : "No";
            default -> value.toString().trim();
        };
        if (text.isEmpty()) {
            return null;
        }
        return text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT - 1) + "…";
    }
}
