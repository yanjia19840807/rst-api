package com.cmacgm.gbs.rst.api.security.dev;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;

import jakarta.servlet.FilterChain;

import com.cmacgm.gbs.rst.api.security.RstAuthenticationToken;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.sso.SsoSessions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class UrlIdentityFilterTests {

    @Mock
    private DevIdentityService identities;

    @Mock
    private FilterChain chain;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void keepsTheSsoUserWhenTheUrlDoesNotNameBothCcgidAndRole() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(token(principal("S00000001", "ADMIN")));
        UrlIdentityFilter filter = new UrlIdentityFilter(identities);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Dev-Ccgid", "S00813982");

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        verify(identities, never()).resolve(any(), any(), any(), eq(true));
        verify(identities, never()).resolve(any(), any(), any(), eq(false));
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("S00000001");
        verify(chain).doFilter(any(), any());
    }

    @Test
    void replacesTheSsoUserWhenBothHeadersArePresent() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(token(principal("S00000001", "ADMIN")));
        when(identities.resolve(eq("S00813982"), eq(Set.of("SUPERVISOR")), eq("GBS CHINA INDIA"), eq(false)))
                .thenReturn(principal("S00813982", "SUPERVISOR"));
        UrlIdentityFilter filter = new UrlIdentityFilter(identities);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Dev-Ccgid", "s00813982");
        request.addHeader("X-Dev-Role", "SUPERVISOR");
        request.addHeader("X-Dev-Center", "GBS CHINA INDIA");

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("S00813982");
        assertThat(SsoSessions.current(request).ccgid()).isEqualTo("S00813982");
        verify(chain).doFilter(any(), any());
    }

    @Test
    void signsInFromTheUrlWhenNobodyIsSignedIn() throws Exception {
        when(identities.loginRoles("S00813982", Set.of("ADMIN"))).thenReturn(Set.of("ADMIN"));
        when(identities.resolve(eq("S00813982"), eq(Set.of("ADMIN")), eq(null), eq(true)))
                .thenReturn(principal("S00813982", "ADMIN"));
        UrlIdentityFilter filter = new UrlIdentityFilter(identities);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Dev-Ccgid", "S00813982");
        request.addHeader("X-Dev-Role", "ADMIN");

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("S00813982");
        assertThat(SsoSessions.current(request).ccgid()).isEqualTo("S00813982");
        verify(chain).doFilter(any(), any());
    }

    @Test
    void staysAnonymousWhenTheUrlNamesOnlyOneOfCcgidOrRole() throws Exception {
        UrlIdentityFilter filter = new UrlIdentityFilter(identities);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Dev-Role", "GOVERNANCE");

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        verify(identities, never()).resolve(any(), any(), any(), eq(true));
        verify(identities, never()).resolve(any(), any(), any(), eq(false));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(any(), any());
    }

    private static RstAuthenticationToken token(RstPrincipal principal) {
        return new RstAuthenticationToken(
                principal,
                "sso",
                principal.roles().stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList());
    }

    private static RstPrincipal principal(String ccgid, String role) {
        return new RstPrincipal(ccgid, ccgid, ccgid + "@example.com", Set.of(role), Set.of("SELF"), null);
    }
}
