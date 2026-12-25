package com.cmacgm.gbs.rst.api.admin.database;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Database page settings.
 *
 * @param restoreEnabled whether an ADMIN may replace this database from a backup
 * @param environment name shown on the page and typed to confirm; blank derives it
 * @param maxUploadSize largest backup file
 * @param maxRestoredSize largest backup after decompression
 */
@ConfigurationProperties("app.database")
public record DatabaseProperties(
        @DefaultValue("false") boolean restoreEnabled,
        @DefaultValue("") String environment,
        @DefaultValue("500MB") DataSize maxUploadSize,
        @DefaultValue("10GB") DataSize maxRestoredSize) {
}
