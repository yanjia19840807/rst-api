package com.cmacgm.gbs.rst.api.security.dev;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Dev identity for a simulated local run.
 *
 * <p>{@code override-enabled} replaces SSO and is for the {@code test} profile.
 * {@code url-override-enabled} honors {@code X-Dev-Ccgid} plus {@code X-Dev-Role}
 * when both headers are present, with or without an SSO session.
 */
@ConfigurationProperties(prefix = "app.security.dev-identity")
public class DevIdentityProperties {

    /**
     * Fallback CCGID when the SPA does not send {@code X-Dev-Ccgid}.
     */
    private String ccgid = "ADMIN001";

    /**
     * Fallback RST role when the SPA does not send {@code X-Dev-Role}.
     */
    private String role = "ADMIN";

    /**
     * Fallback GBS Center when the SPA does not send {@code X-Dev-Center}.
     */
    private String center;

    /**
     * When {@code true}, request headers {@code X-Dev-Ccgid} / {@code X-Dev-Role} /
     * {@code X-Dev-Center} override the configured defaults. Test-only; keep
     * {@code false} once SSO is connected. Runtime profiles leave this {@code false}.
     */
    private boolean overrideEnabled = false;

    /**
     * When {@code true}, both {@code X-Dev-Ccgid} and {@code X-Dev-Role} select the
     * user for that request. No SSO session is required. A missing header leaves the
     * signed-in user, or anonymous. There is no default Admin.
     */
    private boolean urlOverrideEnabled = false;

    public String getCcgid() {
        return ccgid;
    }

    public void setCcgid(String ccgid) {
        this.ccgid = ccgid;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getCenter() {
        return center;
    }

    public void setCenter(String center) {
        this.center = center;
    }

    public boolean isOverrideEnabled() {
        return overrideEnabled;
    }

    public void setOverrideEnabled(boolean overrideEnabled) {
        this.overrideEnabled = overrideEnabled;
    }

    public boolean isUrlOverrideEnabled() {
        return urlOverrideEnabled;
    }

    public void setUrlOverrideEnabled(boolean urlOverrideEnabled) {
        this.urlOverrideEnabled = urlOverrideEnabled;
    }
}
