package com.cmacgm.gbs.rst.api.sourcedata.application;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;

import com.cmacgm.gbs.rst.api.country.CountryMap.MappingRow;
import com.cmacgm.gbs.rst.api.country.SharePointCountryStandards;
import com.cmacgm.gbs.rst.api.country.SharePointCountryStandards.CountryEntry;
import com.cmacgm.gbs.rst.api.country.SharePointCountryStandards.MappingFile;
import com.cmacgm.gbs.rst.api.timesheet.application.GbsProcessCatalog.BrowseRow;
import com.cmacgm.gbs.rst.api.timesheet.application.GbsProcessCatalogSource;
import com.cmacgm.gbs.rst.api.timesheet.application.GbsProcessCatalogSource.CatalogBrowse;

/**
 * Reads the referential sources used while importing. Each call reads SharePoint again.
 */
@Service
public class ReferentialBrowseService {

    private final GbsProcessCatalogSource processes;
    private final SharePointCountryStandards countries;

    /**
     * @param processes GBS Process catalog
     * @param countries REF Customer Country and Country Mapping
     */
    public ReferentialBrowseService(GbsProcessCatalogSource processes, SharePointCountryStandards countries) {
        this.processes = processes;
        this.countries = countries;
    }

    /**
     * @return GBS Process rows read from the current source
     */
    public ReferentialSnapshot<ProcessItem> processes() {
        CatalogBrowse loaded = processes.browse();
        List<ProcessItem> items = loaded.rows().stream().map(ReferentialBrowseService::processItem).toList();
        return new ReferentialSnapshot<>(loaded.origin(), loaded.label(), null, null, Instant.now(), items);
    }

    /**
     * @return REF Customer Country rows read from SharePoint
     */
    public ReferentialSnapshot<CountryItem> countries() {
        List<CountryItem> items = countries.browseCountries().stream()
                .map(ReferentialBrowseService::countryItem)
                .toList();
        return new ReferentialSnapshot<>(
                "sharepoint", "SharePoint · REF Customer Country", null, null, Instant.now(), items);
    }

    /**
     * @return Country Mapping rows read from the newest workbook
     */
    public ReferentialSnapshot<MappingItem> countryMappings() {
        MappingFile file = countries.browseMapping();
        List<MappingItem> items = file.rows().stream().map(ReferentialBrowseService::mappingItem).toList();
        Instant modifiedAt = file.modifiedAt() == null ? null : file.modifiedAt().toInstant();
        return new ReferentialSnapshot<>(
                "workbook", "Country Mapping", file.fileName(), modifiedAt, Instant.now(), items);
    }

    private static ProcessItem processItem(BrowseRow row) {
        return new ProcessItem(
                row.pl3Code(),
                row.level3(),
                row.domain(),
                row.pl1(),
                row.pl2(),
                row.applicability(),
                row.rstApplicable(),
                row.status());
    }

    private static CountryItem countryItem(CountryEntry row) {
        return new CountryItem(row.title(), row.status());
    }

    private static MappingItem mappingItem(MappingRow row) {
        return new MappingItem(text(row.carrier()), text(row.customerCountry()), text(row.converted()));
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    /**
     * @param origin {@code sharepoint}, {@code classpath}, or {@code workbook}
     * @param label where the rows were read from
     * @param fileName workbook name when this snapshot is a file
     * @param modifiedAt workbook modified time
     * @param loadedAt when this API read the source
     * @param items rows
     * @param <T> row type
     */
    public record ReferentialSnapshot<T>(
            String origin,
            String label,
            String fileName,
            Instant modifiedAt,
            Instant loadedAt,
            List<T> items) {
    }

    /**
     * @param pl3Code catalog id
     * @param level3 Level 3 name
     * @param domain catalog domain
     * @param pl1 process level 1
     * @param pl2 process level 2
     * @param applicability source text
     * @param rstApplicable true when sync would keep the row
     * @param status source status
     */
    public record ProcessItem(
            String pl3Code,
            String level3,
            String domain,
            String pl1,
            String pl2,
            String applicability,
            boolean rstApplicable,
            String status) {
    }

    /**
     * @param title REF country name
     * @param status source status
     */
    public record CountryItem(String title, String status) {
    }

    /**
     * @param carrier carrier
     * @param customerCountry source country
     * @param convertedCountry REF country
     */
    public record MappingItem(String carrier, String customerCountry, String convertedCountry) {
    }
}
