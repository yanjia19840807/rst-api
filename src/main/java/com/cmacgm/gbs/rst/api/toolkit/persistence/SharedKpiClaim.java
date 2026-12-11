package com.cmacgm.gbs.rst.api.toolkit.persistence;

import java.util.UUID;

/**
 * One active Shared KPI line held by a Toolkit.
 *
 * @param toolkitId owning toolkit
 * @param toolkitName owning toolkit name
 * @param carrier carrier
 * @param site site
 * @param customerCountry customer country
 */
public record SharedKpiClaim(
        UUID toolkitId,
        String toolkitName,
        String carrier,
        String site,
        String customerCountry) {
}
