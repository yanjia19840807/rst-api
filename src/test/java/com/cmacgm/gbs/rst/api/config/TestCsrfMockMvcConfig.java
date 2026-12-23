package com.cmacgm.gbs.rst.api.config;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.Cookie;

import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Existing MockMvc integration tests issue POST/PUT/DELETE without a browser.
 * Attach a cookie CSRF token so those tests keep exercising business rules.
 *
 * <p>{@code SecurityMockMvcRequestPostProcessors.csrf()} is not used: it replaces
 * the filter's {@code CookieCsrfTokenRepository} for the rest of the JVM.
 */
@Configuration
@Profile("test")
class TestCsrfMockMvcConfig {

    @Bean
    MockMvcBuilderCustomizer csrfMockMvcBuilderCustomizer() {
        return builder -> builder.defaultRequest(
                MockMvcRequestBuilders.get("/").with(new CookieCsrfRequestPostProcessor()));
    }

    static final class CookieCsrfRequestPostProcessor implements RequestPostProcessor {

        @Override
        public MockHttpServletRequest postProcessRequest(MockHttpServletRequest request) {
            String token = UUID.randomUUID().toString();
            List<Cookie> cookies = new ArrayList<>();
            Cookie[] existing = request.getCookies();
            if (existing != null) {
                for (Cookie cookie : existing) {
                    if (!"XSRF-TOKEN".equals(cookie.getName())) {
                        cookies.add(cookie);
                    }
                }
            }
            cookies.add(new Cookie("XSRF-TOKEN", token));
            request.setCookies(cookies.toArray(Cookie[]::new));
            request.addHeader("X-XSRF-TOKEN", token);
            return request;
        }
    }
}
