package com.cmacgm.gbs.rst.api.governance.application;

import java.util.LinkedHashSet;
import java.util.List;

/**
 * Keeps each customer country whole. A comma belongs to the Referential name:
 * {@code HONG KONG SAR, CHINA} is one country, and {@code CHINA} is another.
 */
public final class CommaTokens {

    private CommaTokens() {
    }

    /**
     * Trims each value and keeps first-seen countries. Does not split on commas.
     *
     * @param values country names
     * @return distinct countries in first-seen order
     */
    public static List<String> distinct(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                continue;
            }
            tokens.add(value.trim());
        }
        return List.copyOf(tokens);
    }

    /**
     * Distinct countries, sorted, for dropdown options.
     *
     * @param values country names
     * @return sorted distinct countries
     */
    public static List<String> distinctSorted(List<String> values) {
        return distinct(values).stream().sorted().toList();
    }

    /**
     * Join distinct countries with {@code ", "}.
     *
     * @param values country names
     * @return display text, or empty when there are no countries
     */
    public static String joined(List<String> values) {
        return String.join(", ", distinct(values));
    }

    /**
     * Whether {@code raw} is the same country as {@code selected}.
     *
     * @param raw stored country
     * @param selected selected country
     * @return true when both name the same country
     */
    public static boolean contains(String raw, String selected) {
        if (selected == null || selected.isBlank()) {
            return true;
        }
        return distinct(List.of(raw == null ? "" : raw)).contains(selected.trim());
    }
}
