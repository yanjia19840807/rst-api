package com.cmacgm.gbs.rst.api.security.sso;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.cmacgm.gbs.rst.api.security.RstAuthenticationToken;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Restores the signed-in SSO principal from the HTTP session.
 * A delegation left on the security context is replaced before the request continues.
 */
@Component
@Profile({"dev", "uat", "pre", "prod"})
@ConditionalOnProperty(name = "app.security.dev-identity.override-enabled", havingValue = "false", matchIfMissing = true)
public class SsoSessionFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || delegated(authentication)) {
            RstPrincipal principal = SsoSessions.current(request);
            if (principal != null) {
                SsoSessions.apply(principal);
            }
        }
        filterChain.doFilter(request, response);
    }

    private static boolean delegated(Authentication authentication) {
        return authentication instanceof RstAuthenticationToken token
                && token.getPrincipal() instanceof RstPrincipal principal
                && principal.isDelegated();
    }
}
