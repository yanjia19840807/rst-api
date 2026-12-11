package com.cmacgm.gbs.rst.api.delegation.security;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.delegation.application.DelegationService;
import com.cmacgm.gbs.rst.api.delegation.domain.Delegation;
import com.cmacgm.gbs.rst.api.security.RstAuthenticationToken;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.sso.SsoSessions;
import com.cmacgm.gbs.rst.api.workforce.WorkforceRead;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rebuilds the security principal when {@code X-Rst-Delegation-Id} is present.
 * The signed-in principal stays in the HTTP session. Delegation applies only to this request.
 */
@Component
public class DelegationAuthenticationFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Rst-Delegation-Id";

    private final DelegationService delegations;
    private final WorkforceRead workforce;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * @param delegations activation
     * @param timesheet subject display name
     */
    public DelegationAuthenticationFilter(DelegationService delegations, WorkforceRead workforce) {
        this.delegations = delegations;
        this.workforce = workforce;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        RstAuthenticationToken signedIn = signedInToken(request);
        if (signedIn == null) {
            filterChain.doFilter(request, response);
            return;
        }
        RstPrincipal principal = signedIn.getPrincipal();
        String raw = request.getHeader(HEADER);
        if (raw == null || raw.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }
        UUID delegationId;
        try {
            delegationId = UUID.fromString(raw.trim());
        } catch (IllegalArgumentException exception) {
            writeDelegationEnded(request, response);
            return;
        }
        try {
            Delegation delegation = delegations.requireUsable(delegationId, principal.realCcgid());
            applyForThisRequest(signedIn, effectivePrincipal(principal, delegation));
        } catch (ApiException exception) {
            writeProblem(request, response, exception);
            return;
        }
        filterChain.doFilter(request, response);
    }

    /**
     * The session context is the signed-in user. A previous delegation must not stay there:
     * {@code setAuthentication} on that object would keep the delegate signed in after the header is gone.
     *
     * @param request current request
     * @return signed-in authentication, or null when this request has no RST user to delegate
     */
    private RstAuthenticationToken signedInToken(HttpServletRequest request) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof RstAuthenticationToken token)
                || !(token.getPrincipal() instanceof RstPrincipal principal)) {
            return null;
        }
        if (!principal.isDelegated()) {
            return token;
        }
        RstPrincipal signedIn = SsoSessions.current(request);
        if (signedIn == null) {
            return null;
        }
        SsoSessions.apply(signedIn);
        var restored = SecurityContextHolder.getContext().getAuthentication();
        return restored instanceof RstAuthenticationToken restoredToken ? restoredToken : null;
    }

    /**
     * Installs the delegate on a new context so the session keeps the signed-in user.
     *
     * @param signedIn signed-in authentication
     * @param effective delegate for this request
     */
    private static void applyForThisRequest(RstAuthenticationToken signedIn, RstPrincipal effective) {
        var authorities = effective.roles().stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role.toUpperCase(Locale.ROOT)))
                .toList();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                new RstAuthenticationToken(effective, signedIn.getCredentials(), authorities));
        SecurityContextHolder.setContext(context);
    }

    /**
     * Position coverage keeps the signed-in person and adds that position's current
     * roles. A row with no position is an older grant: the delegate becomes the grantor.
     */
    private RstPrincipal effectivePrincipal(RstPrincipal actor, Delegation delegation) {
        if (delegation.getSubjectPositionId() != null && !delegation.getSubjectPositionId().isBlank()) {
            return coverPosition(actor, delegation);
        }
        return becomeDelegator(actor, delegation);
    }

    private RstPrincipal coverPosition(RstPrincipal actor, Delegation delegation) {
        List<String> liveRoles = workforce.roleTypesOfPosition(delegation.getSubjectPositionId());
        Set<String> roles = new LinkedHashSet<>();
        if (liveRoles != null && !liveRoles.isEmpty()) {
            roles.addAll(liveRoles);
        } else {
            roles.addAll(delegation.roleSet());
        }
        String center = actor.center() == null || actor.center().isBlank()
                ? delegation.getDelegatorCenter()
                : actor.center();
        return new RstPrincipal(
                actor.ccgid(),
                actor.displayName(),
                actor.email(),
                Set.copyOf(roles),
                scopesOf(actor),
                center,
                actor.ccgid(),
                actor.displayName(),
                delegation.getId(),
                delegation.getSubjectPositionId());
    }

    private RstPrincipal becomeDelegator(RstPrincipal actor, Delegation delegation) {
        String subjectName = workforce.displayNameByCcgid(delegation.getDelegatorCcgid());
        if (subjectName == null || subjectName.isBlank()) {
            subjectName = delegation.getDelegatorName();
        }
        return new RstPrincipal(
                delegation.getDelegatorCcgid(),
                subjectName,
                actor.email(),
                delegation.roleSet(),
                scopesOf(actor),
                delegation.getDelegatorCenter(),
                actor.ccgid(),
                actor.displayName(),
                delegation.getId());
    }

    private static Set<String> scopesOf(RstPrincipal actor) {
        return actor.scopes() == null ? Set.of() : actor.scopes();
    }

    private void writeDelegationEnded(HttpServletRequest request, HttpServletResponse response) throws IOException {
        writeProblem(
                request,
                response,
                new ApiException(
                        HttpStatus.FORBIDDEN,
                        "delegation-inactive",
                        "Delegation ended. You are back to your own account."));
    }

    private void writeProblem(HttpServletRequest request, HttpServletResponse response, ApiException exception)
            throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
        problem.setTitle(exception.status().getReasonPhrase());
        problem.setType(URI.create("https://rst.cmacgm.com/problems/" + exception.code()));
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(exception.status().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
