package com.cmacgm.gbs.rst.api.common.paging;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.common.error.ApiException;

import org.springframework.http.HttpStatus;

/**
 * Optional column sort for lists that are filtered in memory and then paged.
 * A blank sort keeps the caller's order. Blank values stay last in either direction.
 */
public final class ListSort {

    private ListSort() {
    }

    /**
     * @param items rows already in their default order
     * @param sort column id, blank to keep {@code items}
     * @param direction {@code asc} or {@code desc}; blank uses ascending for text columns
     * @param fields allowed column ids
     * @param textFields columns whose first direction is ascending
     * @param keys value for each allowed column
     * @param <T> row type
     * @return a new list when a sort is applied, otherwise {@code items}
     */
    public static <T> List<T> order(
            List<T> items,
            String sort,
            String direction,
            Set<String> fields,
            Set<String> textFields,
            Map<String, Function<T, ?>> keys) {
        if (sort == null || sort.isBlank()) {
            return items;
        }
        String field = sort.trim();
        if (!fields.contains(field) || !keys.containsKey(field)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "invalid-list-sort",
                    "Unsupported list sort: " + sort);
        }
        boolean ascending = ascending(field, direction, textFields);
        Function<T, ?> key = keys.get(field);
        List<T> copy = new ArrayList<>(items);
        copy.sort((left, right) -> compare(key.apply(left), key.apply(right), ascending));
        return copy;
    }

    private static boolean ascending(String field, String direction, Set<String> textFields) {
        if (direction == null || direction.isBlank()) {
            return textFields.contains(field);
        }
        String normalized = direction.trim().toLowerCase(Locale.ROOT);
        if ("asc".equals(normalized)) {
            return true;
        }
        if ("desc".equals(normalized)) {
            return false;
        }
        throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "invalid-list-sort",
                "Unsupported list sort direction: " + direction);
    }

    private static int compare(Object left, Object right, boolean ascending) {
        boolean leftBlank = blank(left);
        boolean rightBlank = blank(right);
        if (leftBlank && rightBlank) {
            return 0;
        }
        if (leftBlank) {
            return 1;
        }
        if (rightBlank) {
            return -1;
        }
        int result = compareValues(left, right);
        return ascending ? result : -result;
    }

    private static boolean blank(Object value) {
        return value == null || (value instanceof String text && text.isBlank());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static int compareValues(Object left, Object right) {
        if (left instanceof String leftText && right instanceof String rightText) {
            return leftText.compareToIgnoreCase(rightText);
        }
        if (left instanceof Comparable comparable && left.getClass().isInstance(right)) {
            return comparable.compareTo(right);
        }
        return String.valueOf(left).compareToIgnoreCase(String.valueOf(right));
    }
}
