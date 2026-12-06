package com.cmacgm.gbs.rst.api.security.sso;

import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Authorization-code exchange against Microsoft identity platform.
 */
@Component
@Profile({"dev", "uat", "pre", "prod"})
@ConditionalOnProperty(name = "app.security.dev-identity.override-enabled", havingValue = "false", matchIfMissing = true)
public class AzureOidcClient {

    private final SsoProperties properties;
    private final JwtDecoder jwtDecoder;
    private final RestClient restClient;

    /**
     * @param properties client settings
     * @param jwtDecoder ID-token signature / issuer check
     */
    public AzureOidcClient(SsoProperties properties, JwtDecoder jwtDecoder) {
        this.properties = properties;
        this.jwtDecoder = jwtDecoder;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(20));
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    /**
     * @param state CSRF token
     * @param nonce ID-token nonce
     * @return Azure authorize URL
     */
    public String authorizationUrl(String state, String nonce) {
        return properties.authorizeUri()
                + "?client_id=" + enc(properties.clientId())
                + "&response_type=code"
                + "&redirect_uri=" + enc(properties.redirectUri())
                + "&response_mode=query"
                + "&scope=" + enc("openid profile email")
                + "&state=" + enc(state)
                + "&nonce=" + enc(nonce);
    }

    /**
     * Exchanges the code and validates the ID token.
     *
     * @param code authorization code
     * @param expectedNonce nonce stored at /auth
     * @return validated ID token
     */
    public Jwt exchangeCode(String code, String expectedNonce) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", properties.redirectUri());
        form.add("scope", "openid profile email");
        Map<?, ?> body;
        try {
            body = restClient.post()
                    .uri(properties.tokenUri())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(Map.class);
        } catch (RuntimeException ex) {
            throw new SsoException("sso-token-exchange", "Could not complete sign-in with Azure AD.", ex);
        }
        if (body == null || body.get("id_token") == null) {
            throw new SsoException("sso-id-token-missing", "Azure AD did not return an ID token.");
        }
        Jwt jwt;
        try {
            jwt = jwtDecoder.decode(String.valueOf(body.get("id_token")));
        } catch (RuntimeException ex) {
            throw new SsoException("sso-id-token-invalid", "The sign-in token could not be verified.", ex);
        }
        List<String> audience = jwt.getAudience() == null ? List.of() : jwt.getAudience();
        if (audience.stream().noneMatch(properties.clientId()::equals)) {
            throw new SsoException("sso-audience-invalid", "The sign-in token is not for this application.");
        }
        String nonce = jwt.getClaimAsString("nonce");
        if (expectedNonce == null || !expectedNonce.equals(nonce)) {
            throw new SsoException("sso-nonce-invalid", "The sign-in token nonce does not match.");
        }
        return jwt;
    }

    /**
     * @param postLogoutRedirect frontend origin + /
     * @return Azure logout URL
     */
    public String logoutUrl(String postLogoutRedirect) {
        return properties.logoutUri() + "?post_logout_redirect_uri=" + enc(postLogoutRedirect);
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
