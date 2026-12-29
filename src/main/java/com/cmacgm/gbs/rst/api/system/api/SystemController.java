package com.cmacgm.gbs.rst.api.system.api;

import java.util.List;

import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.system.application.ConnectionCheckService;
import com.cmacgm.gbs.rst.api.system.application.ConnectionCheckService.ConnectionRow;
import com.cmacgm.gbs.rst.api.system.application.MailTestService;
import com.cmacgm.gbs.rst.api.system.application.MailTestService.MailState;
import com.cmacgm.gbs.rst.api.system.application.MailTestService.TestRecipient;
import com.cmacgm.gbs.rst.api.system.application.SystemOverviewService;
import com.cmacgm.gbs.rst.api.system.application.SystemOverviewService.Overview;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The System page: whether the things RST depends on can be reached.
 */
@RestController
@RequestMapping("/api/v1/admin/system")
@PreAuthorize("hasRole('ADMIN')")
public class SystemController {

    private final ConnectionCheckService connections;

    private final MailTestService mail;
    private final SystemOverviewService overviews;

    /**
     * @param connections database and outside services
     * @param mail test message
     * @param overviews versions and usage
     */
    public SystemController(
            ConnectionCheckService connections, MailTestService mail, SystemOverviewService overviews) {
        this.connections = connections;
        this.mail = mail;
        this.overviews = overviews;
    }

    /**
     * @param items one row per connection
     * @param mail last test email; mail is only checked by sending one
     * @param testRecipient address offered for the next test
     */
    public record ConnectionsView(List<ConnectionRow> items, MailState mail, TestRecipient testRecipient) {
    }

    /**
     * @param recipient single address the test email goes to
     */
    public record TestMailRequest(
            @NotBlank @Size(max = 254) @Email(regexp = "[^\\s@,;<>]+@[^\\s@,;<>]+\\.[^\\s@,;<>]+")
            String recipient) {
    }

    /**
     * @param refresh check again instead of using the last minute's answers
     * @param principal signed-in administrator
     * @return connection rows
     */
    @GetMapping("/connections")
    public ConnectionsView connections(
            @RequestParam(defaultValue = "false") boolean refresh,
            @AuthenticationPrincipal RstPrincipal principal) {
        return new ConnectionsView(
                connections.check(refresh), mail.current(), mail.suggestedRecipient(principal));
    }

    /**
     * @param id connection key
     * @return that connection, checked again
     */
    @GetMapping("/connections/{id}")
    public ConnectionRow connection(@PathVariable String id) {
        return connections.checkOne(id);
    }

    /**
     * @param zone reader's time zone
     * @return versions and the daily operation counts
     */
    @GetMapping("/overview")
    public Overview overview(@RequestParam(defaultValue = "UTC") String zone) {
        return overviews.overview(zone);
    }

    /**
     * Changes no data, so it writes no audit event.
     *
     * @param request where to send it
     * @param principal signed-in administrator
     * @return result of the test
     */
    @PostMapping("/mail-test")
    public MailState sendTestMail(
            @Valid @RequestBody TestMailRequest request, @AuthenticationPrincipal RstPrincipal principal) {
        return mail.send(principal, request.recipient());
    }
}
