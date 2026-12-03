package com.cmacgm.gbs.rst.api.country;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

/**
 * REF Customer Country list and the Production Country Mapping workbook.
 * Column positions stay in code.
 */
@ConfigurationProperties(prefix = "country")
public class CountryProperties {

    private static final String DEFAULT_SITE =
            "https://cmacgmgroup.sharepoint.com/sites/CMA-GlobalBusinessServices";
    private static final String DEFAULT_LIST = "REF Customer Country";
    private static final String DEFAULT_MAPPING_SITE =
            "https://cmacgmgroup.sharepoint.com/sites/CMA-SharedKPIAutomation";
    private static final String DEFAULT_LIBRARY = "Timesheet";
    private static final String DEFAULT_FOLDER = "4.RST/3.Production/Country Mapping";

    @NestedConfigurationProperty
    private Standard sharepoint = new Standard();

    @NestedConfigurationProperty
    private Mapping mapping = new Mapping();

    public Standard getSharepoint() {
        return sharepoint;
    }

    public void setSharepoint(Standard sharepoint) {
        this.sharepoint = sharepoint == null ? new Standard() : sharepoint;
    }

    public Mapping getMapping() {
        return mapping;
    }

    public void setMapping(Mapping mapping) {
        this.mapping = mapping == null ? new Mapping() : mapping;
    }

    /**
     * SharePoint list of active customer country names. The name column is {@code Title}.
     */
    public static class Standard {

        private String site = DEFAULT_SITE;
        private String list = DEFAULT_LIST;

        public String getSite() {
            return site;
        }

        public void setSite(String site) {
            this.site = blank(site, DEFAULT_SITE);
        }

        public String getList() {
            return list;
        }

        public void setList(String list) {
            this.list = blank(list, DEFAULT_LIST);
        }
    }

    /**
     * Workbook folder on the Timesheet library. UAT and Production share this folder.
     */
    public static class Mapping {

        private String site = DEFAULT_MAPPING_SITE;
        private String library = DEFAULT_LIBRARY;
        private String folder = DEFAULT_FOLDER;

        public String getSite() {
            return site;
        }

        public void setSite(String site) {
            this.site = blank(site, DEFAULT_MAPPING_SITE);
        }

        public String getLibrary() {
            return library;
        }

        public void setLibrary(String library) {
            this.library = blank(library, DEFAULT_LIBRARY);
        }

        public String getFolder() {
            return folder;
        }

        public void setFolder(String folder) {
            this.folder = blank(folder, DEFAULT_FOLDER);
        }
    }

    private static String blank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
