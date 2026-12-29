package com.cmacgm.gbs.rst.api.config;

import com.cmacgm.gbs.rst.api.delegation.security.DelegationAuthenticationFilter;
import com.cmacgm.gbs.rst.api.security.ProblemSecurityHandler;
import com.cmacgm.gbs.rst.api.security.dev.DevAuthenticationFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * Security chain only when {@code override-enabled} is true on the uat profile.
 * Runtime uat leaves that switch off and uses {@link ProductionSecurityConfig}.
 * The live Timesheet sync test turns the switch on so that run does not start Azure SSO.
 * HTTP auth is open and method security is off on this chain.
 */
@Configuration
@EnableMethodSecurity(prePostEnabled = false)
@Profile("uat")
@ConditionalOnProperty(name = "app.security.dev-identity.override-enabled", havingValue = "true")
public class DevSecurityConfig {

    /**
     * Builds an open Security filter chain for local development.
     *
     * @param http HTTP security builder
     * @param devAuthenticationFilter filter that injects the demo principal
     * @param problemSecurityHandler kept for consistent error mapping
     * @return security filter chain
     * @throws Exception if the chain cannot be built
     */
    @Bean
    SecurityFilterChain devSecurityFilterChain(
            HttpSecurity http,
            DevAuthenticationFilter devAuthenticationFilter,
            DelegationAuthenticationFilter delegationAuthenticationFilter,
            ProblemSecurityHandler problemSecurityHandler) throws Exception {
        return http
                .csrf(csrf -> csrf.spa())
                .cors(cors -> {})
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**")
                        .permitAll()
                        .requestMatchers("/actuator", "/actuator/**")
                        .hasRole("ADMIN")
                        .anyRequest()
                        .permitAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemSecurityHandler)
                        .accessDeniedHandler(problemSecurityHandler))
                .addFilterBefore(devAuthenticationFilter, AnonymousAuthenticationFilter.class)
                .addFilterAfter(delegationAuthenticationFilter, DevAuthenticationFilter.class)
                .build();
    }
}
