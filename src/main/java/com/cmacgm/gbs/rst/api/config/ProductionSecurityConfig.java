package com.cmacgm.gbs.rst.api.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;

import com.cmacgm.gbs.rst.api.delegation.security.DelegationAuthenticationFilter;
import com.cmacgm.gbs.rst.api.security.ProblemSecurityHandler;
import com.cmacgm.gbs.rst.api.security.dev.DevIdentityService;
import com.cmacgm.gbs.rst.api.security.dev.UrlIdentityFilter;
import com.cmacgm.gbs.rst.api.security.sso.SsoSessionFilter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

@Configuration
@EnableMethodSecurity
@Profile({"dev", "uat", "pre", "prod"})
@ConditionalOnProperty(name = "app.security.dev-identity.override-enabled", havingValue = "false", matchIfMissing = true)
public class ProductionSecurityConfig {

    /**
     * URL identity may open the same HTTP session as SSO. The servlet container
     * must not also register this filter, or it would run before the session is restored.
     *
     * @param identities CCGID resolver, present when the URL switch is on
     * @return security filter, not a container filter
     */
    @Bean
    @ConditionalOnProperty(name = "app.security.dev-identity.url-override-enabled", havingValue = "true")
    UrlIdentityFilter urlIdentityFilter(DevIdentityService identities) {
        return new UrlIdentityFilter(identities);
    }

    /**
     * @param filter URL identity filter
     * @return registration that keeps the filter inside the security chain only
     */
    @Bean
    @ConditionalOnProperty(name = "app.security.dev-identity.url-override-enabled", havingValue = "true")
    FilterRegistrationBean<UrlIdentityFilter> urlIdentityFilterRegistration(UrlIdentityFilter filter) {
        FilterRegistrationBean<UrlIdentityFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    SecurityFilterChain productionSecurityFilterChain(
            HttpSecurity http,
            SsoSessionFilter ssoSessionFilter,
            ObjectProvider<UrlIdentityFilter> urlIdentity,
            DelegationAuthenticationFilter delegationAuthenticationFilter,
            ProblemSecurityHandler problemSecurityHandler) throws Exception {
        HttpSecurity chain = http
                .csrf(csrf -> csrf.spa())
                .cors(cors -> {})
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**")
                        .permitAll()
                        .requestMatchers("/actuator", "/actuator/**")
                        .hasRole("ADMIN")
                        .requestMatchers(
                                "/api/sso/auth",
                                "/api/sso/callback",
                                "/api/sso/logout",
                                "/error")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemSecurityHandler)
                        .accessDeniedHandler(problemSecurityHandler))
                .addFilterBefore(ssoSessionFilter, AnonymousAuthenticationFilter.class);
        UrlIdentityFilter urlFilter = urlIdentity.getIfAvailable();
        if (urlFilter != null) {
            chain = chain.addFilterAfter(urlFilter, SsoSessionFilter.class);
        }
        Class<? extends Filter> delegationAfter = urlFilter == null ? SsoSessionFilter.class : UrlIdentityFilter.class;
        return chain.addFilterAfter(delegationAuthenticationFilter, delegationAfter).build();
    }
}
