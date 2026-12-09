package com.cmacgm.gbs.rst.api.country;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.country.CountryMap.MappingRow;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphModels.GraphDriveItem;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.cmacgm.gbs.rst.api.timesheet.config.TimesheetSharePointProperties;
import com.cmacgm.gbs.rst.api.timesheet.domain.TimesheetSyncErrorCode;

/**
 * Reads the configured REF list and the newest workbook in the Country Mapping folder.
 */
@Component
public class SharePointCountryStandards implements CountryStandards {

    private static final String[] TITLE_AND_STATUS = {"Title", "Status"};

    private final MicrosoftGraphService graph;
    private final CountryProperties properties;
    private final TimesheetSharePointProperties timesheetLibrary;

    public SharePointCountryStandards(
            MicrosoftGraphService graph,
            CountryProperties properties,
            TimesheetSharePointProperties timesheetLibrary) {
        this.graph = graph;
        this.properties = properties;
        this.timesheetLibrary = timesheetLibrary;
    }

    @Override
    public Set<String> activeTitles() {
        try {
            List<Map<String, Object>> items = graph.getListItemFields(
                    properties.getSharepoint().getSite(),
                    properties.getSharepoint().getList(),
                    TITLE_AND_STATUS);
            Set<String> titles = new LinkedHashSet<>();
            for (Map<String, Object> fields : items) {
                if (fields == null || !"active".equalsIgnoreCase(text(fields.get("Status")))) {
                    continue;
                }
                String title = text(fields.get("Title"));
                if (!title.isBlank()) {
                    titles.add(title);
                }
            }
            if (titles.isEmpty()) {
                throw unavailable("REF Customer Country has no active names.");
            }
            return Set.copyOf(titles);
        } catch (ApiException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw unavailable("REF Customer Country could not be read.");
        }
    }

    @Override
    public CountryMap load() {
        Set<String> titles = activeTitles();
        try {
            requireTimesheetLibrary();
            GraphDriveItem file = newestWorkbook();
            try (InputStream content = graph.getDriveItemContentById(file.id())) {
                List<MappingRow> rows = CountryMappingWorkbook.parse(new ByteArrayInputStream(content.readAllBytes()));
                return CountryMap.of(titles, rows);
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException | UncheckedIOException ex) {
            throw unavailable("Country Mapping workbook could not be read.");
        } catch (RuntimeException ex) {
            throw unavailable("Country Mapping could not be read.");
        }
    }

    /**
     * Every REF Customer Country name, including names sync does not use.
     *
     * @return title and status
     */
    public List<CountryEntry> browseCountries() {
        try {
            List<Map<String, Object>> items = graph.getListItemFields(
                    properties.getSharepoint().getSite(),
                    properties.getSharepoint().getList(),
                    TITLE_AND_STATUS);
            List<CountryEntry> rows = new ArrayList<>();
            for (Map<String, Object> fields : items) {
                if (fields == null) {
                    continue;
                }
                String title = text(fields.get("Title"));
                if (title.isBlank()) {
                    continue;
                }
                rows.add(new CountryEntry(title, text(fields.get("Status"))));
            }
            return List.copyOf(rows);
        } catch (ApiException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw unavailable("REF Customer Country could not be read.");
        }
    }

    /**
     * The newest Country Mapping workbook, without checking REF names.
     *
     * @return file name, modified time, and rows
     */
    public MappingFile browseMapping() {
        try {
            requireTimesheetLibrary();
            GraphDriveItem file = newestWorkbook();
            try (InputStream content = graph.getDriveItemContentById(file.id())) {
                List<MappingRow> rows = CountryMappingWorkbook.parse(
                        new ByteArrayInputStream(content.readAllBytes()));
                return new MappingFile(file.name(), file.lastModifiedDateTime(), rows);
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException | UncheckedIOException ex) {
            throw unavailable("Country Mapping workbook could not be read.");
        } catch (RuntimeException ex) {
            throw unavailable("Country Mapping could not be read.");
        }
    }

    /**
     * @param title REF country name
     * @param status source status, such as Active
     */
    public record CountryEntry(String title, String status) {
    }

    /**
     * @param fileName workbook name
     * @param modifiedAt SharePoint modified time
     * @param rows mapping rows
     */
    public record MappingFile(String fileName, OffsetDateTime modifiedAt, List<MappingRow> rows) {
    }

    private void requireTimesheetLibrary() {
        String expectedLibrary = timesheetLibrary.library();
        String configuredLibrary = properties.getMapping().getLibrary();
        if (expectedLibrary != null
                && configuredLibrary != null
                && !expectedLibrary.equalsIgnoreCase(configuredLibrary)) {
            throw unavailable("Country Mapping library must be the Timesheet library.");
        }
        String expectedSite = timesheetLibrary.site();
        String configuredSite = properties.getMapping().getSite();
        if (expectedSite != null && configuredSite != null && !expectedSite.equalsIgnoreCase(configuredSite)) {
            throw unavailable("Country Mapping site must be the Timesheet site.");
        }
    }

    private GraphDriveItem newestWorkbook() {
        List<GraphDriveItem> children = graph.getChildrenByFolderPath(properties.getMapping().getFolder());
        return children.stream()
                .filter(GraphDriveItem::isFile)
                .filter(item -> item.name() != null && item.name().toLowerCase(Locale.ROOT).endsWith(".xlsx"))
                .max(Comparator.comparing(
                                GraphDriveItem::lastModifiedDateTime,
                                Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(item -> item.name(), Comparator.nullsFirst(String::compareTo)))
                .orElseThrow(() -> unavailable("Country Mapping has no workbook."));
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim().replaceAll("\\s+", " ");
    }

    private static ApiException unavailable(String message) {
        return new ApiException(HttpStatus.CONFLICT, TimesheetSyncErrorCode.SOURCE_UNAVAILABLE.code(), message);
    }
}
