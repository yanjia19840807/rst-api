package com.cmacgm.gbs.rst.api.country;

import java.util.Set;

/**
 * Active REF Customer Country names and the Country Mapping workbook.
 */
@FunctionalInterface
public interface CountryStandards {

    /**
     * @return carrier and country lookup against the active titles
     */
    CountryMap load();

    /**
     * @return active {@code Title} values from REF Customer Country
     */
    default Set<String> activeTitles() {
        return load().standardTitles();
    }
}
