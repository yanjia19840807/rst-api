package com.cmacgm.gbs.rst.api.process;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

/**
 * GBS Process catalog loaded from the SharePoint list.
 */
@ConfigurationProperties(prefix = "process")
public class ProcessProperties {

    private static final String DEFAULT_SITE =
            "https://cmacgmgroup.sharepoint.com/sites/CMA-GlobalBusinessServices";
    private static final String DEFAULT_LIST = "GBS Process";

    @NestedConfigurationProperty
    private SharePoint sharepoint = new SharePoint();

    public SharePoint getSharepoint() {
        return sharepoint;
    }

    public void setSharepoint(SharePoint sharepoint) {
        this.sharepoint = sharepoint == null ? new SharePoint() : sharepoint;
    }

    /**
     * SharePoint list that hosts the GBS Process catalog.
     */
    public static class SharePoint {

        private String site = DEFAULT_SITE;
        private String list = DEFAULT_LIST;

        public String getSite() {
            return site;
        }

        public void setSite(String site) {
            this.site = site == null || site.isBlank() ? DEFAULT_SITE : site.trim();
        }

        public String getList() {
            return list;
        }

        public void setList(String list) {
            this.list = list == null || list.isBlank() ? DEFAULT_LIST : list.trim();
        }
    }
}
