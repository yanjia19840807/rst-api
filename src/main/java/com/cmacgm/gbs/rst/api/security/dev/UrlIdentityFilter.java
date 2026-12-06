package com.cmacgm.gbs.rst.api.security.dev;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.security.RstAuthenticationToken;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Uses the request's CCGID and role when both headers are present.
 * That identity does not require an SSO session. A request missing either header
 * keeps the signed-in SSO user, or stays anonymous. There is no default Admin.
 */
public class UrlIdentityFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(UrlIdentityFilter.class);

    private final DevIdentityService identities;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * @param identities same resolver the test profile uses for a named CCGID
     */
    public UrlIdentityFilter(DevIdentityService identities) {
        this.identities = identities;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        RstAuthenticationToken token = current instanceof RstAuthenticationToken existing ? existing : null;
        RstPrincipal signedIn = token == null ? null : token.getPrincipal();
        String headerCcgid = request.getHeader("X-Dev-Ccgid");
        String headerRole = request.getHeader("X-Dev-Role");
        if (isBlank(headerCcgid) || isBlank(headerRole)) {
            filterChain.doFilter(request, response);
            return;
        }
        String ccgid = headerCcgid.trim().toUpperCase(Locale.ROOT);
        Set<String> roles;
        boolean ssoCenter;
        try {
            String requested = headerRole.trim().toUpperCase(Locale.ROOT);
            if (requested.equals("USER")
                    || requested.equals("LTH")
                    || requested.equals("GOVERNANCE")
                    || requested.equals("ADMIN")) {
                Set<String> ssoNames = requested.equals("USER") ? Set.of() : Set.of(requested);
                roles = identities.loginRoles(ccgid, ssoNames);
                ssoCenter = true;
            } else {
                String product = requested.equals("LTH") ? "LOCAL_TRANSFORMATION_HEAD" : requested;
                roles = Set.of(DevRoles.requireValid(product));
                ssoCenter = !DevRoles.SEAT_ROLES.contains(product);
            }
        } catch (IllegalArgumentException ex) {
            writeProblem(response, request, new ApiException(
                    HttpStatus.BAD_REQUEST, "dev-identity-role", ex.getMessage()));
            return;
        } catch (ApiException ex) {
            writeProblem(response, request, ex);
            return;
        }
        String center = ssoCenter ? null : blankToNull(request.getHeader("X-Dev-Center"));
        RstPrincipal principal = identities.resolve(ccgid, roles, center, ssoCenter);
        if (signedIn == null) {
            log.info("URL identity ccgid={} roles={} with no SSO session", principal.ccgid(), roles);
        } else {
            log.info(
                    "URL identity ccgid={} roles={} replacing SSO ccgid={}",
                    principal.ccgid(),
                    roles,
                    signedIn.ccgid());
        }
        SecurityContextHolder.getContext().setAuthentication(new RstAuthenticationToken(
                principal,
                token == null ? "url" : token.getCredentials(),
                roles.stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList()));
        filterChain.doFilter(request, response);
    }

    private void writeProblem(
            HttpServletResponse response, HttpServletRequest request, ApiException exception)
            throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                exception.status(), exception.getMessage());
        problem.setTitle(exception.status().getReasonPhrase());
        problem.setType(URI.create("https://rst.cmacgm.com/problems/" + exception.code()));
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(exception.status().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
