package com.cmacgm.gbs.rst.api.security.sso;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.security.RstAuthenticationToken;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

class SsoSessionFilterTests {

    private final SsoSessionFilter filter = new SsoSessionFilter();

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void restoresTheSignedInPrincipalWhenTheContextWasLeftDelegated() throws Exception {
        RstPrincipal signedIn = signedIn();
        RstPrincipal stuck = new RstPrincipal(
                "S001",
                "Owner",
                "owner@cma-cgm.com",
                Set.of("AGENT"),
                Set.of(),
                "GBS INDIA",
                "S003",
                "Peer",
                UUID.randomUUID(),
                "POS-AGT");
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new RstAuthenticationToken(
                stuck,
                "sso",
                List.of(new SimpleGrantedAuthority("ROLE_AGENT"))));
        SecurityContextHolder.setContext(context);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.getSession(true).setAttribute(SsoSessions.PRINCIPAL, signedIn);
        request.getSession().setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);

        filter.doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) -> {
            RstPrincipal current = ((RstAuthenticationToken) SecurityContextHolder.getContext().getAuthentication())
                    .getPrincipal();
            assertThat(current.ccgid()).isEqualTo("S003");
            assertThat(current.isDelegated()).isFalse();
            assertThat(current.roles()).containsExactly("SUPERVISOR");
        });

        RstPrincipal stored = ((RstAuthenticationToken) context.getAuthentication()).getPrincipal();
        assertThat(stored.ccgid()).isEqualTo("S003");
        assertThat(stored.isDelegated()).isFalse();
    }

    @Test
    void leavesAnExistingSignedInPrincipalInPlace() throws Exception {
        RstPrincipal signedIn = signedIn();
        RstPrincipal other = new RstPrincipal(
                "S001",
                "Other",
                "other@cma-cgm.com",
                Set.of("AGENT"),
                Set.of(),
                null);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new RstAuthenticationToken(
                signedIn,
                "sso",
                List.of(new SimpleGrantedAuthority("ROLE_SUPERVISOR"))));
        SecurityContextHolder.setContext(context);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.getSession(true).setAttribute(SsoSessions.PRINCIPAL, other);

        filter.doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) -> {
            RstPrincipal current = ((RstAuthenticationToken) SecurityContextHolder.getContext().getAuthentication())
                    .getPrincipal();
            assertThat(current).isEqualTo(signedIn);
        });
    }

    @Test
    void appliesTheSignedInPrincipalWhenNoAuthenticationIsPresent() throws Exception {
        RstPrincipal signedIn = signedIn();
        SecurityContextHolder.clearContext();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.getSession(true).setAttribute(SsoSessions.PRINCIPAL, signedIn);

        filter.doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) -> {
            RstPrincipal current = ((RstAuthenticationToken) SecurityContextHolder.getContext().getAuthentication())
                    .getPrincipal();
            assertThat(current).isEqualTo(signedIn);
        });
    }

    private static RstPrincipal signedIn() {
        return new RstPrincipal(
                "S003",
                "Peer",
                "peer@cma-cgm.com",
                Set.of("SUPERVISOR"),
                Set.of(),
                "GBS INDIA");
    }
}
