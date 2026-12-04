package com.cmacgm.gbs.rst.api.country;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Customer country to one active REF Customer Country name.
 * A name already on that list is kept. Any other name uses the Carrier and
 * Customer Country row in Country Mapping.
 */
public final class CountryMap {

    private static final String CONFLICT = "\u0000";

    private final boolean passthrough;
    private final Map<String, String> standardsByFold;
    private final Map<String, String> convertedByPair;

    private CountryMap(
            boolean passthrough,
            Map<String, String> standardsByFold,
            Map<String, String> convertedByPair) {
        this.passthrough = passthrough;
        this.standardsByFold = Map.copyOf(standardsByFold);
        this.convertedByPair = Map.copyOf(convertedByPair);
    }

    /**
     * Keeps the trimmed country. Tests use this so a sync does not call SharePoint.
     *
     * @return map that does not consult REF Customer Country
     */
    public static CountryMap keepingRaw() {
        return new CountryMap(true, Map.of(), Map.of());
    }

    /**
     * @param standardTitles active REF {@code Title} values
     * @param rows mapping workbook rows
     * @return lookup
     */
    public static CountryMap of(Set<String> standardTitles, List<MappingRow> rows) {
        Map<String, String> standards = new LinkedHashMap<>();
        if (standardTitles != null) {
            for (String title : standardTitles) {
                String name = trim(title);
                if (name != null) {
                    standards.putIfAbsent(fold(name), name);
                }
            }
        }
        Map<String, String> pairs = new LinkedHashMap<>();
        if (rows != null) {
            for (MappingRow row : rows) {
                String carrier = fold(row == null ? null : row.carrier());
                String country = fold(row == null ? null : row.customerCountry());
                if (carrier == null || country == null) {
                    continue;
                }
                String converted = trim(row.converted());
                String key = carrier + "\u0001" + country;
                String existing = pairs.get(key);
                if (existing == null) {
                    pairs.put(key, converted == null ? "" : converted);
                } else if (CONFLICT.equals(existing) || !existing.equalsIgnoreCase(converted == null ? "" : converted)) {
                    pairs.put(key, CONFLICT);
                }
            }
        }
        return new CountryMap(false, standards, pairs);
    }

    /**
     * @return active standard names, empty for {@link #keepingRaw()}
     */
    public Set<String> standardTitles() {
        return Set.copyOf(standardsByFold.values());
    }

    /**
     * @param carrier Timesheet or SKPI carrier
     * @param customerCountry Timesheet customer country or SKPI COUNTRY
     * @return converted standard name, or a row issue message
     */
    public Outcome convert(String carrier, String customerCountry) {
        if (passthrough) {
            String country = trim(customerCountry);
            return country == null
                    ? new Outcome(null, "Customer country is empty.")
                    : new Outcome(country, null);
        }
        String countryKey = fold(customerCountry);
        if (countryKey == null) {
            return new Outcome(null, "Carrier or customer country is empty.");
        }
        String carrierKey = fold(carrier);
        String shownCarrier = trim(carrier);
        String shownCountry = trim(customerCountry);
        if (carrierKey != null) {
            String converted = convertedByPair.get(carrierKey + "\u0001" + countryKey);
            if (converted != null) {
                return mapped(shownCarrier, shownCountry, converted);
            }
        }
        String standard = standardsByFold.get(countryKey);
        if (standard != null) {
            return new Outcome(standard, null);
        }
        if (carrierKey == null) {
            return new Outcome(null, "Carrier or customer country is empty.");
        }
        return new Outcome(null, shownCarrier + " / " + shownCountry + " is not in Country Mapping.");
    }

    private Outcome mapped(String shownCarrier, String shownCountry, String converted) {
        if (CONFLICT.equals(converted)) {
            return new Outcome(
                    null,
                    shownCarrier + " / " + shownCountry + " maps to more than one Converted Country.");
        }
        if (converted.isEmpty()) {
            return new Outcome(null, shownCarrier + " / " + shownCountry + " has an empty Converted Country.");
        }
        String standard = standardsByFold.get(fold(converted));
        if (standard == null) {
            return new Outcome(
                    null,
                    shownCarrier + " / " + shownCountry + " converts to " + converted
                            + ", which is not an active REF Customer Country.");
        }
        return new Outcome(standard, null);
    }

    private static String fold(String value) {
        String trimmed = trim(value);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    private static String trim(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim().replaceAll("\\s+", " ");
        return text.isEmpty() ? null : text;
    }

    /**
     * One workbook row before duplicate detection.
     *
     * @param carrier first column
     * @param customerCountry second column
     * @param converted third column
     */
    public record MappingRow(String carrier, String customerCountry, String converted) {
    }

    /**
     * @param country REF spelling when {@link #message()} is null
     * @param message row issue when the pair cannot be used
     */
    public record Outcome(String country, String message) {

        public boolean ok() {
            return message == null;
        }
    }
}
