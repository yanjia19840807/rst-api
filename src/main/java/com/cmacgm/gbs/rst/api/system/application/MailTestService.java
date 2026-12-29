package com.cmacgm.gbs.rst.api.system.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.logging.RequestId;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.cmacgm.gbs.rst.api.mail.application.MailAddressLookup;
import com.cmacgm.gbs.rst.api.mail.application.MailProperties;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Sends one test message to the address an administrator enters and reports whether the
 * mail service took it. The last result is kept in memory.
 */
@Service
public class MailTestService {

    private static final Logger log = LoggerFactory.getLogger(MailTestService.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final Duration PAUSE = Duration.ofMinutes(1);
    /** Address made up for a simulated sign-in. Mail to it goes nowhere. */
    private static final String SIMULATED_DOMAIN = "@dev.local";

    /** Result of the last test. */
    public enum Status {
        NOT_USED,
        NOT_TESTED,
        ACCEPTED,
        FAILED,
        UNKNOWN
    }

    /**
     * @param status result
     * @param testedAt when the test ran
     * @param recipient address it was sent to
     * @param message why it was not accepted
     */
    public record MailState(Status status, Instant testedAt, String recipient, String message) {
    }

    /**
     * @param address address to offer, or null
     * @param redirected true when every mail goes there whatever is entered
     */
    public record TestRecipient(String address, boolean redirected) {
    }

    private final MailProperties settings;
    private final MicrosoftGraphService graph;
    private final MailAddressLookup addresses;
    private final Clock clock;
    private final Duration timeout;
    private final ExecutorService executor =
            Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("mail-test-", 0).factory());

    private volatile MailState last = new MailState(Status.NOT_TESTED, null, null, null);
    private Instant attemptedAt;

    @Autowired
    public MailTestService(
            MailProperties settings, MicrosoftGraphService graph, MailAddressLookup addresses, Clock clock) {
        this(settings, graph, addresses, clock, TIMEOUT);
    }

    MailTestService(
            MailProperties settings,
            MicrosoftGraphService graph,
            MailAddressLookup addresses,
            Clock clock,
            Duration timeout) {
        this.settings = settings;
        this.graph = graph;
        this.addresses = addresses;
        this.clock = clock;
        this.timeout = timeout;
    }

    /**
     * @return the last result, or that mail is off here
     */
    public MailState current() {
        if (!settings.enabled()) {
            return new MailState(Status.NOT_USED, null, null, "Outgoing mail is turned off in this environment.");
        }
        return last;
    }

    /**
     * @param principal signed-in administrator
     * @return address to offer in the form: the redirect inbox, else their own, or null
     */
    public TestRecipient suggestedRecipient(RstPrincipal principal) {
        if (settings.redirectEnabled()) {
            return new TestRecipient(settings.redirectTo(), true);
        }
        try {
            return new TestRecipient(ownAddress(principal), false);
        } catch (RuntimeException ex) {
            // Only a suggestion; the connection list must still show when the database is down.
            log.warn("Could not look up the administrator's address", ex);
            return new TestRecipient(null, false);
        }
    }

    /**
     * @param principal administrator asking for the test
     * @param entered address typed by them; ignored where mail is redirected
     * @return result of this test
     */
    public MailState send(RstPrincipal principal, String entered) {
        if (!settings.enabled()) {
            return current();
        }
        String recipient = settings.redirectEnabled() ? settings.redirectTo() : entered.trim();
        takeTurn();
        last = deliver(recipient, principal.realCcgid());
        // Any address may be entered, so keep who sent to whom.
        log.info("Test email to {} {}, requested by {}", recipient, last.status(), principal.realCcgid());
        return last;
    }

    @PreDestroy
    void close() {
        executor.shutdownNow();
    }

    private MailState deliver(String recipient, String ccgid) {
        if (!graph.properties().hasCredentials()) {
            return result(Status.FAILED, recipient, "Microsoft Graph credentials are missing.");
        }
        String html = "<p>This is a test email from the Right Sizing Tool, requested by "
                + ccgid.replace("&", "&amp;").replace("<", "&lt;") + ".</p>";
        Future<?> sending = executor.submit(
                RequestId.carry(() -> graph.sendMail("RST test email", html, List.of(recipient))));
        try {
            sending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return result(Status.ACCEPTED, recipient, null);
        } catch (TimeoutException ex) {
            return result(Status.UNKNOWN, recipient,
                    "No answer within " + timeout.toSeconds() + " seconds. The email may still arrive.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return result(Status.UNKNOWN, recipient, "The test was interrupted. The email may still arrive.");
        } catch (ExecutionException ex) {
            log.warn("Test email failed", ex.getCause());
            return result(Status.FAILED, recipient, FailureText.of(ex.getCause()));
        }
    }

    private MailState result(Status status, String recipient, String message) {
        return new MailState(status, clock.instant(), recipient, message);
    }

    private synchronized void takeTurn() {
        Instant now = clock.instant();
        if (attemptedAt != null && now.isBefore(attemptedAt.plus(PAUSE))) {
            long seconds = Math.max(1, Duration.between(now, attemptedAt.plus(PAUSE)).toSeconds());
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "mail-test-too-soon",
                    "Wait " + seconds + " seconds before sending another test email.");
        }
        attemptedAt = now;
    }

    /** The Timesheet address is the one notifications use; the sign-in address is the fallback. */
    private String ownAddress(RstPrincipal principal) {
        String address = addresses.emailOf(principal.realCcgid());
        if ((address == null || address.isBlank()) && !principal.isDelegated()) {
            String signedIn = principal.email();
            if (signedIn != null && !signedIn.toLowerCase(Locale.ROOT).endsWith(SIMULATED_DOMAIN)) {
                address = signedIn;
            }
        }
        return address == null || address.isBlank() ? null : address.trim();
    }
}
