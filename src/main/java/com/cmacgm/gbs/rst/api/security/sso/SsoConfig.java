package com.cmacgm.gbs.rst.api.security.sso;

import java.time.Duration;
import java.util.Locale;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestOperations;
import org.springframework.web.client.RestTemplate;

/**
 * Azure ID-token decoder for the SSO callback. Not used as a resource server.
 */
@Configuration
@Profile({"dev", "uat", "pre", "prod"})
@ConditionalOnProperty(name = "app.security.dev-identity.override-enabled", havingValue = "false", matchIfMissing = true)
@EnableConfigurationProperties(SsoProperties.class)
public class SsoConfig {

    /**
     * @param properties tenant / client
     * @return decoder pinned to the Entra issuer
     */
    @Bean
    JwtDecoder jwtDecoder(SsoProperties properties) {
        if (properties.tenantId() == null || properties.tenantId().isBlank()) {
            throw new IllegalStateException("AZURE_TENANT_ID is required in dev, uat, pre, and prod");
        }
        if (properties.clientId() == null || properties.clientId().isBlank()) {
            throw new IllegalStateException("AZURE_CLIENT_ID is required in dev, uat, pre, and prod");
        }
        if (properties.redirectUri() == null || properties.redirectUri().isBlank()) {
            throw new IllegalStateException("AZURE_REDIRECT_URI is required in dev, uat, pre, and prod");
        }
        if (properties.clientSecret() == null || properties.clientSecret().isBlank()) {
            throw new IllegalStateException("AZURE_CLIENT_SECRET is required in dev, uat, pre, and prod");
        }
        String env = properties.env() == null ? "" : properties.env().trim().toUpperCase(Locale.ROOT);
        if (!SsoRoleParser.ENVS.contains(env)) {
            throw new IllegalStateException("SSO_ENV must be DEV, UAT, PRE, or PROD");
        }
        return new LazyIssuerJwtDecoder(properties.issuer());
    }

    /**
     * Loads Entra metadata on the first ID token, not during application startup.
     * A timeout talking to {@code login.microsoftonline.com} then fails that sign-in
     * and the next sign-in tries again.
     *
     * <p>Nimbus's built-in client times out after 500ms. From this network the
     * OpenID configuration and JWKS often take longer than that, so the first
     * sign-in uses a 10s connect / 20s read budget instead.
     */
    private static final class LazyIssuerJwtDecoder implements JwtDecoder {

        private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
        private static final Duration READ_TIMEOUT = Duration.ofSeconds(20);

        private final String issuer;
        private volatile JwtDecoder delegate;

        private LazyIssuerJwtDecoder(String issuer) {
            this.issuer = issuer;
        }

        @Override
        public Jwt decode(String token) throws JwtException {
            JwtDecoder current = delegate;
            if (current == null) {
                synchronized (this) {
                    current = delegate;
                    if (current == null) {
                        current = NimbusJwtDecoder.withIssuerLocation(issuer)
                                .restOperations(microsoft())
                                .build();
                        delegate = current;
                    }
                }
            }
            return current.decode(token);
        }

        private static RestOperations microsoft() {
            SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
            requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
            requestFactory.setReadTimeout(READ_TIMEOUT);
            return new RestTemplate(requestFactory);
        }
    }
}
