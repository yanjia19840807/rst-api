package com.cmacgm.gbs.rst.api.tms.persistence;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Nulls;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.tms.domain.TmsSession;
import com.cmacgm.gbs.rst.api.toolkit.domain.Toolkit;
import com.cmacgm.gbs.rst.api.toolkit.domain.ToolkitSubtask;

import org.springframework.http.HttpStatus;

/**
 * Whitelisted session-list sort. Text columns start ascending; times and amounts start descending.
 */
public record TmsSessionSort(String field, boolean ascending) {

    public static final TmsSessionSort DEFAULT = new TmsSessionSort("startedAt", false);

    private static final Set<String> FIELDS = Set.of(
            "id",
            "toolkitName",
            "center",
            "domain",
            "pl1",
            "pl2",
            "pl3",
            "subtaskName",
            "startedAt",
            "endedAt",
            "pausedAt",
            "duration",
            "cycleTime",
            "reference",
            "volume");

    private static final Set<String> TEXT_FIELDS = Set.of(
            "id",
            "toolkitName",
            "center",
            "domain",
            "pl1",
            "pl2",
            "pl3",
            "subtaskName",
            "reference");

    public static TmsSessionSort parse(String sort, String direction) {
        if (sort == null || sort.isBlank()) {
            return DEFAULT;
        }
        String field = sort.trim();
        if (!FIELDS.contains(field)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "invalid-session-sort",
                    "Unsupported TMS session sort: " + sort);
        }
        if (direction == null || direction.isBlank()) {
            return new TmsSessionSort(field, TEXT_FIELDS.contains(field));
        }
        String normalized = direction.trim().toLowerCase(Locale.ROOT);
        if ("asc".equals(normalized)) {
            return new TmsSessionSort(field, true);
        }
        if ("desc".equals(normalized)) {
            return new TmsSessionSort(field, false);
        }
        throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "invalid-session-sort",
                "Unsupported TMS session sort direction: " + direction);
    }

    /**
     * Toolkit and subtask values are scalar subqueries. Joining them into the session
     * query makes Hibernate fail while subselect-loading pause intervals.
     */
    public List<Order> orders(CriteriaQuery<?> criteria, Root<TmsSession> root, CriteriaBuilder builder) {
        List<Order> orders = new ArrayList<>();
        orders.add(order(builder, expression(criteria, root, builder), ascending));
        if (!"startedAt".equals(field)) {
            orders.add(order(builder, root.get("startedAt"), false));
        }
        if (!"id".equals(field)) {
            orders.add(order(builder, builder.lower(root.get("sessionNo")), true));
        }
        return orders;
    }

    private Expression<?> expression(
            CriteriaQuery<?> criteria, Root<TmsSession> root, CriteriaBuilder builder) {
        return switch (field) {
            case "id" -> builder.lower(root.get("sessionNo"));
            case "toolkitName" -> associatedText(criteria, root, builder, Toolkit.class, "toolkit", "name");
            case "center" -> associatedText(criteria, root, builder, Toolkit.class, "toolkit", "center");
            case "domain" -> associatedText(criteria, root, builder, Toolkit.class, "toolkit", "domain");
            case "pl1" -> associatedText(criteria, root, builder, Toolkit.class, "toolkit", "pl1");
            case "pl2" -> associatedText(criteria, root, builder, Toolkit.class, "toolkit", "pl2");
            case "pl3" -> associatedText(criteria, root, builder, Toolkit.class, "toolkit", "pl3Name");
            case "subtaskName" -> associatedText(
                    criteria, root, builder, ToolkitSubtask.class, "toolkitSubtask", "name");
            case "startedAt" -> root.get("startedAt");
            case "endedAt" -> root.get("endedAt");
            case "pausedAt" -> root.get("pausedAt");
            case "duration" -> root.get("netDurationSeconds");
            case "cycleTime" -> cycleTime(root, builder);
            case "reference" -> builder.lower(root.get("reference"));
            case "volume" -> root.get("processedVolume");
            default -> root.get("startedAt");
        };
    }

    private static <T> Expression<String> associatedText(
            CriteriaQuery<?> criteria,
            Root<TmsSession> root,
            CriteriaBuilder builder,
            Class<T> type,
            String association,
            String attribute) {
        Subquery<String> query = criteria.subquery(String.class);
        Root<T> associated = query.from(type);
        query.select(builder.lower(associated.get(attribute)));
        query.where(builder.equal(associated.get("id"), root.get(association).get("id")));
        return query;
    }

    private static Expression<Number> cycleTime(Root<TmsSession> root, CriteriaBuilder builder) {
        Expression<BigDecimal> volume = builder.nullif(root.get("processedVolume"), BigDecimal.ZERO);
        return builder.quot(builder.toBigDecimal(root.get("netDurationSeconds")), volume);
    }

    private static Order order(CriteriaBuilder builder, Expression<?> expression, boolean ascending) {
        return ascending ? builder.asc(expression, Nulls.LAST) : builder.desc(expression, Nulls.LAST);
    }
}
