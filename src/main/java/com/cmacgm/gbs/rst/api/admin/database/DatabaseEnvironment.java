package com.cmacgm.gbs.rst.api.admin.database;

import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.stereotype.Component;

/**
 * Name of the environment this database belongs to. A local run uses the UAT
 * profile, so a database on this computer is called {@code LOCAL}, not UAT.
 */
@Component
public class DatabaseEnvironment {

    public static final String LOCAL = "LOCAL";

    private final String name;

    /**
     * @param properties optional explicit name
     * @param connection database address
     * @param ssoEnvironment DEV / UAT / PRE / PROD of the active profile
     */
    public DatabaseEnvironment(
            DatabaseProperties properties,
            JdbcConnectionDetails connection,
            @Value("${app.security.sso.env:}") String ssoEnvironment) {
        this.name = resolve(properties.environment(), connection.getJdbcUrl(), ssoEnvironment);
    }

    static String resolve(String configured, String jdbcUrl, String ssoEnvironment) {
        if (configured != null && !configured.isBlank()) {
            return configured.trim().toUpperCase(Locale.ROOT);
        }
        String url = jdbcUrl == null ? "" : jdbcUrl.toLowerCase(Locale.ROOT);
        if (url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1|\\[::1])[:/].*")) {
            return LOCAL;
        }
        return ssoEnvironment == null || ssoEnvironment.isBlank()
                ? "UNKNOWN"
                : ssoEnvironment.trim().toUpperCase(Locale.ROOT);
    }

    public String name() {
        return name;
    }
}
