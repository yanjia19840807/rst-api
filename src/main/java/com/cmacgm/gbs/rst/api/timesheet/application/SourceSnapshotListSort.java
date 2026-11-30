package com.cmacgm.gbs.rst.api.timesheet.application;

import java.util.Locale;
import java.util.Set;

import com.cmacgm.gbs.rst.api.common.error.ApiException;

import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

/**
 * Column sort for Recent uploads. A blank sort keeps newest {@code startedAt} first.
 */
public final class SourceSnapshotListSort {

    private static final Set<String> FIELDS = Set.of(
            "center",
            "kind",
            "status",
            "syncDate",
            "sourceType",
            "sourceFileName",
            "startedAt",
            "completedAt");

    private static final Set<String> TEXT = Set.of(
            "center", "kind", "status", "sourceType", "sourceFileName");

    private SourceSnapshotListSort() {
    }

    public static Sort toSort(String sort, String direction) {
        if (sort == null || sort.isBlank()) {
            return Sort.by(descending("startedAt"));
        }
        String field = sort.trim();
        if (!FIELDS.contains(field)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "invalid-list-sort",
                    "Unsupported list sort: " + sort);
        }
        Sort.Order primary = ascending(field, direction) ? ascending(field) : descending(field);
        if ("startedAt".equals(field)) {
            return Sort.by(primary);
        }
        return Sort.by(primary, descending("startedAt"));
    }

    private static boolean ascending(String field, String direction) {
        if (direction == null || direction.isBlank()) {
            return TEXT.contains(field);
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

    private static Sort.Order ascending(String field) {
        Sort.Order order = Sort.Order.asc(field).with(Sort.NullHandling.NULLS_LAST);
        return TEXT.contains(field) ? order.ignoreCase() : order;
    }

    private static Sort.Order descending(String field) {
        Sort.Order order = Sort.Order.desc(field).with(Sort.NullHandling.NULLS_LAST);
        return TEXT.contains(field) ? order.ignoreCase() : order;
    }
}
