package com.cmacgm.gbs.rst.api.security.sso;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Parses RST App Role values without renaming NAME.
 *
 * <p>DEV and UAT are {@code CMACGM_APP_RST_{NAME}_{ENV}}. PRE uses the same
 * {@code _UAT} suffix. PROD has no suffix: {@code CMACGM_APP_RST_{NAME}}.
 */
public final class SsoRoleParser {

    public static final String PREFIX = "CMACGM_APP_RST_";
    public static final Set<String> NAMES = Set.of(
            "USER", "LTH", "GOVERNANCE", "ADMIN");
    /** Deployment values for {@code SSO_ENV}. */
    public static final Set<String> ENVS = Set.of("DEV", "UAT", "PRE", "PROD");
    /** Suffixes written on the token. PROD roles omit the suffix. */
    private static final Set<String> TOKEN_SUFFIXES = Set.of("DEV", "UAT");

    private SsoRoleParser() {
    }

    /**
     * Parsed SSO role.
     *
     * @param name USER / LTH / GOVERNANCE / ADMIN
     * @param env token marker DEV / UAT / PROD. PROD means the value had no suffix.
     *            A PRE deployment carries the UAT marker.
     */
    public record Parsed(String name, String env) {
    }

    /**
     * Strict single-role parse (env must match).
     *
     * @param raw token role value
     * @param expectedEnv current deployment
     * @return parsed name and env
     */
    public static Parsed parse(String raw, String expectedEnv) {
        String expected = requireExpectedEnv(expectedEnv);
        Parsed parsed = tryParse(raw).orElseThrow(() -> new SsoException(
                raw == null || raw.isBlank() ? "sso-role-missing" : "sso-role-invalid",
                raw == null || raw.isBlank()
                        ? "SSO role is missing."
                        : "SSO role is not a RST application role."));
        if (!accepts(expected, parsed.env())) {
            throw new SsoException("sso-env-mismatch", "SSO role does not match this environment.");
        }
        return parsed;
    }

    /**
     * Collects all RST App Role names that match the current deployment env.
     * Non-RST claims are skipped. An empty result means the token has no role for
     * this environment, and the caller treats that as USER. A role for another
     * environment still fails.
     *
     * @param rawRoles token {@code roles} claim values
     * @param expectedEnv current deployment
     * @return SSO names such as {@code USER}, {@code ADMIN}; empty when none match
     */
    public static Set<String> parseNames(Collection<String> rawRoles, String expectedEnv) {
        String expected = requireExpectedEnv(expectedEnv);
        if (rawRoles == null || rawRoles.isEmpty()) {
            return Set.of();
        }
        Set<String> matched = new LinkedHashSet<>();
        boolean sawWrongEnv = false;
        for (String raw : rawRoles) {
            Optional<Parsed> parsed = tryParse(raw);
            if (parsed.isEmpty()) {
                continue;
            }
            if (accepts(expected, parsed.get().env())) {
                matched.add(parsed.get().name());
            } else {
                sawWrongEnv = true;
            }
        }
        if (!matched.isEmpty()) {
            return Set.copyOf(matched);
        }
        if (sawWrongEnv) {
            throw new SsoException("sso-env-mismatch", "SSO role does not match this environment.");
        }
        return Set.of();
    }

    /**
     * Best-effort parse without env check.
     *
     * @param raw token role value
     * @return parsed role when the value is a known RST App Role
     */
    public static Optional<Parsed> tryParse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!value.startsWith(PREFIX)) {
            return Optional.empty();
        }
        String rest = value.substring(PREFIX.length());
        if (NAMES.contains(rest)) {
            return Optional.of(new Parsed(rest, "PROD"));
        }
        int split = rest.lastIndexOf('_');
        if (split <= 0 || split == rest.length() - 1) {
            return Optional.empty();
        }
        String name = rest.substring(0, split);
        String suffix = rest.substring(split + 1);
        if (!NAMES.contains(name) || !TOKEN_SUFFIXES.contains(suffix)) {
            return Optional.empty();
        }
        return Optional.of(new Parsed(name, suffix));
    }

    /**
     * PRE reads the {@code _UAT} suffix. PROD reads an unsuffixed role, whose
     * marker is {@code PROD}. DEV and UAT match their own suffix.
     */
    private static boolean accepts(String deployment, String tokenMarker) {
        if ("PRE".equals(deployment)) {
            return "UAT".equals(tokenMarker);
        }
        return deployment.equals(tokenMarker);
    }

    private static String requireExpectedEnv(String expectedEnv) {
        String expected = expectedEnv == null ? "" : expectedEnv.trim().toUpperCase(Locale.ROOT);
        if (!ENVS.contains(expected)) {
            throw new SsoException("sso-env-unconfigured", "SSO environment is not configured.");
        }
        return expected;
    }
}
