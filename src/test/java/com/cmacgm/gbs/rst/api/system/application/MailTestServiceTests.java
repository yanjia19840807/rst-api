package com.cmacgm.gbs.rst.api.system.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphProperties;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.cmacgm.gbs.rst.api.mail.application.MailAddressLookup;
import com.cmacgm.gbs.rst.api.mail.application.MailProperties;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.system.application.MailTestService.MailState;
import com.cmacgm.gbs.rst.api.system.application.MailTestService.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class MailTestServiceTests {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-29T06:00:00Z"), ZoneOffset.UTC);

    private final MicrosoftGraphService graph = mock(MicrosoftGraphService.class);
    private final MailAddressLookup addresses = mock(MailAddressLookup.class);
    private final RstPrincipal admin = principal("admin@cma-cgm.com");

    @BeforeEach
    void credentials() {
        when(graph.properties()).thenReturn(new MicrosoftGraphProperties(null, "tenant", "client", "secret"));
    }

    @Test
    void sendsToTheEnteredAddress() {
        MailState state = service(true, null).send(admin, " someone@example.com ");

        assertThat(state.status()).isEqualTo(Status.ACCEPTED);
        assertThat(state.recipient()).isEqualTo("someone@example.com");
        assertThat(state.testedAt()).isEqualTo(CLOCK.instant());
        verify(graph).sendMail(eq("RST test email"), anyString(), eq(List.of("someone@example.com")));
    }

    @Test
    void sendsToTheRedirectAddressWhenOneIsSet() {
        MailTestService service = service(true, "inbox@cma-cgm.com");

        assertThat(service.suggestedRecipient(admin).redirected()).isTrue();
        assertThat(service.send(admin, "someone@example.com").recipient()).isEqualTo("inbox@cma-cgm.com");
    }

    @Test
    void offersTheAdministratorsOwnAddress() {
        when(addresses.emailOf("ADMIN001")).thenReturn("admin@timesheet.local");

        assertThat(service(true, null).suggestedRecipient(admin).address()).isEqualTo("admin@timesheet.local");
        assertThat(service(true, null).suggestedRecipient(principal("other@cma-cgm.com")).address())
                .isEqualTo("admin@timesheet.local");
    }

    @Test
    void doesNotOfferAMadeUpSignInAddress() {
        assertThat(service(true, null).suggestedRecipient(principal("admin001@dev.local")).address()).isNull();
    }

    @Test
    void reportsWhyTheMailServiceRefused() {
        doThrow(new ApiException(HttpStatus.BAD_GATEWAY, "graph-request-failed",
                "Graph request failed for send mail (HTTP 403): denied"))
                .when(graph).sendMail(anyString(), anyString(), any());

        MailState state = service(true, null).send(admin, "someone@example.com");

        assertThat(state.status()).isEqualTo(Status.FAILED);
        assertThat(state.message()).isEqualTo("Access was refused (HTTP 403).");
    }

    @Test
    void failsWithoutCredentialsInsteadOfSkippingQuietly() {
        when(graph.properties()).thenReturn(new MicrosoftGraphProperties(null, "", "", ""));

        MailState state = service(true, null).send(admin, "someone@example.com");

        assertThat(state.status()).isEqualTo(Status.FAILED);
        verify(graph, never()).sendMail(anyString(), anyString(), any());
    }

    @Test
    void doesNotClaimAnOutcomeWhenThereIsNoAnswer() {
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            release.await();
            return null;
        }).when(graph).sendMail(anyString(), anyString(), any());
        MailTestService service = new MailTestService(
                new MailProperties(true, null, "from@cma-cgm.com"), graph, addresses, CLOCK, Duration.ofMillis(100));

        assertThat(service.send(admin, "someone@example.com").status()).isEqualTo(Status.UNKNOWN);
        release.countDown();
        service.close();
    }

    @Test
    void allowsOneTestAMinute() {
        MailTestService service = service(true, null);
        service.send(admin, "someone@example.com");

        assertThatThrownBy(() -> service.send(admin, "someone@example.com"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Wait 60 seconds");
    }

    @Test
    void sendsNothingWhereMailIsOff() {
        MailState state = service(false, null).send(admin, "someone@example.com");

        assertThat(state.status()).isEqualTo(Status.NOT_USED);
        verify(graph, never()).sendMail(anyString(), anyString(), any());
    }

    private MailTestService service(boolean enabled, String redirectTo) {
        return new MailTestService(
                new MailProperties(enabled, redirectTo, "from@cma-cgm.com"), graph, addresses, CLOCK);
    }

    private static RstPrincipal principal(String email) {
        return new RstPrincipal("ADMIN001", "Admin", email, Set.of("ADMIN"), Set.of(), "GBS INDIA");
    }
}
