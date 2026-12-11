package com.cmacgm.gbs.rst.api.common.web;

import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Reads repeated query parameters without splitting a value on commas.
 * {@code HONG KONG SAR, CHINA} is one Referential country.
 */
public final class RawQueryParameters {

    private RawQueryParameters() {
    }

    /**
     * @param request current request
     * @param name query parameter name
     * @return non-blank values in request order
     */
    public static List<String> values(HttpServletRequest request, String name) {
        String[] values = request.getParameterValues(name);
        if (values == null || values.length == 0) {
            return List.of();
        }
        List<String> raw = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                raw.add(value);
            }
        }
        return List.copyOf(raw);
    }
}
