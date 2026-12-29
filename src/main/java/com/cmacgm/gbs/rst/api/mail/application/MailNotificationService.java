package com.cmacgm.gbs.rst.api.mail.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.cmacgm.gbs.rst.api.common.logging.RequestId;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.cmacgm.gbs.rst.api.mail.domain.MailType;
import com.cmacgm.gbs.rst.api.mail.domain.SsoProfile;
import com.cmacgm.gbs.rst.api.mail.persistence.SsoProfileRepository;

/**
 * Resolves SSO addresses, honors switches, and sends Graph mail off the request thread.
 */
@Service
public class MailNotificationService {

    private static final Logger log = LoggerFactory.getLogger(MailNotificationService.class);

    private final SsoProfileRepository profiles;
    private final MailPreferenceService preferences;
    private final MailAddressLookup addresses;
    private final MicrosoftGraphService graph;
    private final MailProperties mailSettings;

    /**
     * @param profiles LTH / ADMIN directory
     * @param preferences switches
     * @param addresses Timesheet emp_email
     * @param graph sendMail
     * @param mailSettings outgoing-mail enable / redirect
     */
    public MailNotificationService(
            SsoProfileRepository profiles,
            MailPreferenceService preferences,
            MailAddressLookup addresses,
            MicrosoftGraphService graph,
            MailProperties mailSettings) {
        this.profiles = profiles;
        this.preferences = preferences;
        this.addresses = addresses;
        this.graph = graph;
        this.mailSettings = mailSettings;
    }

    /**
     * Awaiting-approval mail to one Timesheet occupant.
     *
     * @param ccgid occupant
     * @param exercise case
     */
    public void notifyApprovalRequested(String ccgid, RstExercise exercise) {
        notifyApprovalRequested(ccgid == null ? List.of() : List.of(ccgid), exercise);
    }

    /**
     * Awaiting-approval mail to every occupant of the dispatched position.
     *
     * @param ccgids occupants
     * @param exercise case
     */
    public void notifyApprovalRequested(Collection<String> ccgids, RstExercise exercise) {
        List<String> recipients = distinctCcgids(ccgids);
        if (recipients.isEmpty()) {
            log.info("Approval mail skipped: no occupant CCGID");
            return;
        }
        sendToCcgids(
                MailType.WORKFLOW,
                recipients,
                subject("RST approval needed", exercise),
                body("An Exercise is waiting for your approval.", exercise, null));
    }

    /**
     * Awaiting-approval mail to the single LTH of the Exercise Center.
     *
     * @param center toolkit center
     * @param exercise case
     */
    public void notifyLthApprovalRequested(String center, RstExercise exercise) {
        SsoProfile lth = latestLth(center);
        if (lth == null) {
            log.info("LTH approval mail skipped: no SSO profile for center {}", center);
            return;
        }
        sendToCcgids(
                MailType.WORKFLOW,
                List.of(lth.getCcgid()),
                subject("RST approval needed", exercise),
                body("An Exercise is waiting for your approval.", exercise, null));
    }

    /**
     * Tells prior approvers that a case they already approved was returned.
     *
     * @param ccgids approvers from the current submit cycle
     * @param exercise case
     * @param comments return comments
     */
    public void notifyPriorApproversReturned(List<String> ccgids, RstExercise exercise, String comments) {
        if (ccgids == null || ccgids.isEmpty()) {
            return;
        }
        sendToCcgids(
                MailType.WORKFLOW,
                ccgids,
                subject("RST Exercise returned", exercise),
                body("An Exercise you approved was returned to the Supervisor.", exercise, comments));
    }

    /**
     * Returned / approved mail. One preference switch covers all workflow mail.
     *
     * @param outcome returned / approved
     * @param ownerCcgid supervisor
     * @param exercise case
     * @param comments decision comments
     */
    public void notifyOwner(OwnerOutcome outcome, String ownerCcgid, RstExercise exercise, String comments) {
        if (outcome == null) {
            return;
        }
        sendToCcgids(
                MailType.WORKFLOW,
                List.of(ownerCcgid),
                subject(outcome.subject(), exercise),
                body(outcome.headline(), exercise, comments));
    }

    /**
     * Supervisor outcome copy. Preference is always {@link MailType#WORKFLOW}.
     */
    public enum OwnerOutcome {
        RETURNED("RST Exercise returned", "Your Exercise was returned."),
        APPROVED("RST Exercise approved", "Your Exercise was approved.");

        private final String subject;
        private final String headline;

        OwnerOutcome(String subject, String headline) {
            this.subject = subject;
            this.headline = headline;
        }

        String subject() {
            return subject;
        }

        String headline() {
            return headline;
        }
    }

    /**
     * Timesheet addresses of LTHs and Admins who still want sync-failure mail.
     *
     * @return emails
     */
    public List<String> timesheetSyncFailedAddresses() {
        Set<String> emails = new LinkedHashSet<>();
        for (SsoProfile profile : profiles.findByRole("LOCAL_TRANSFORMATION_HEAD")) {
            addIfSendable(emails, MailType.TIMESHEET_SYNC_FAILED, profile.getCcgid());
        }
        for (SsoProfile profile : profiles.findByRole("ADMIN")) {
            addIfSendable(emails, MailType.TIMESHEET_SYNC_FAILED, profile.getCcgid());
        }
        return List.copyOf(emails);
    }

    /**
     * Sends to opted-in CCGIDs that have a Timesheet email.
     *
     * @param type mail type
     * @param ccgids recipients
     * @param subject subject
     * @param html body
     */
    private static List<String> distinctCcgids(Collection<String> ccgids) {
        if (ccgids == null || ccgids.isEmpty()) {
            return List.of();
        }
        List<String> recipients = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String raw : ccgids) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String ccgid = raw.trim();
            if (seen.add(ccgid.toUpperCase(Locale.ROOT))) {
                recipients.add(ccgid);
            }
        }
        return recipients;
    }

    public void sendToCcgids(MailType type, List<String> ccgids, String subject, String html) {
        if (type == null || ccgids == null || ccgids.isEmpty()) {
            return;
        }
        if (!outgoingEnabled()) {
            log.info("RST mail skipped: mail.enabled is false");
            return;
        }
        List<String> intended = new ArrayList<>();
        Set<String> emails = new LinkedHashSet<>();
        for (String raw : ccgids) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String ccgid = raw.trim().toUpperCase(Locale.ROOT);
            intended.add(ccgid);
            if (mailSettings.redirectEnabled()) {
                String email = addresses.emailOf(ccgid);
                if (email != null && !email.isBlank()) {
                    emails.add(email.trim());
                }
            } else {
                addIfSendable(emails, type, ccgid);
            }
        }
        if (mailSettings.redirectEnabled()) {
            String label = emails.isEmpty() ? String.join(", ", intended) : String.join(", ", emails);
            dispatch(subject + " [intended: " + label + "]", html, List.of(mailSettings.redirectTo()));
            return;
        }
        dispatch(subject, html, List.copyOf(emails));
    }

    /**
     * Sends already-resolved addresses. Honors {@code mail.enabled} and {@code redirect-to}.
     *
     * @param subject subject
     * @param html body
     * @param to addresses
     */
    public void sendAddresses(String subject, String html, List<String> to) {
        if (!outgoingEnabled()) {
            log.info("RST mail skipped: mail.enabled is false");
            return;
        }
        if (to == null || to.isEmpty()) {
            return;
        }
        if (mailSettings.redirectEnabled()) {
            dispatch(subject + " [intended: " + String.join(", ", to) + "]", html, List.of(mailSettings.redirectTo()));
            return;
        }
        dispatch(subject, html, to);
    }

    /**
     * @return false when the environment switch is off
     */
    public boolean outgoingEnabled() {
        return mailSettings != null && mailSettings.enabled();
    }

    /**
     * @param subject subject
     * @param html body
     * @param to addresses
     */
    public void dispatch(String subject, String html, List<String> to) {
        if (to == null || to.isEmpty()) {
            return;
        }
        CompletableFuture.runAsync(RequestId.carry(() -> {
            try {
                graph.sendMail(subject, html, to);
            } catch (RuntimeException ex) {
                log.warn("RST mail was not sent: {}", ex.getMessage());
            }
        }));
    }

    private void addIfSendable(Set<String> emails, MailType type, String ccgid) {
        if (ccgid == null || ccgid.isBlank()) {
            log.info("Mail {} skipped: no CCGID", type == null ? "?" : type.id());
            return;
        }
        String email = addresses.emailOf(ccgid);
        if (email == null || email.isBlank()) {
            log.info("Mail {} skipped: {} has no Timesheet email", type.id(), ccgid);
            return;
        }
        if (!preferences.isEnabled(ccgid, type)) {
            return;
        }
        emails.add(email.trim());
    }

    private SsoProfile latestLth(String center) {
        if (center == null || center.isBlank()) {
            return null;
        }
        List<SsoProfile> matches = profiles.findByRoleAndCenterIgnoreCaseOrderBySeenAtDesc("LOCAL_TRANSFORMATION_HEAD", center.trim());
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private static String subject(String prefix, RstExercise exercise) {
        String code = exercise == null || exercise.getExerciseCode() == null ? "" : exercise.getExerciseCode();
        return code.isBlank() ? prefix : prefix + ": " + code;
    }

    static String body(String headline, RstExercise exercise, String comments) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"Exercise", exercise == null ? "—" : dash(exercise.getExerciseCode())});
        if (exercise != null && exercise.getToolkitSnapshot() != null) {
            rows.add(new String[] {"GBS Center", dash(exercise.getToolkitSnapshot().getCenter())});
            rows.add(new String[] {"Domain", dash(exercise.getToolkitSnapshot().getDomain())});
        }
        if (comments != null && !comments.isBlank()) {
            rows.add(new String[] {"Comments", comments});
        }
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>\n<html lang=\"en\">\n<body>\n")
                .append("<div style=\"font-size: 16px;\">")
                .append(escape(headline))
                .append("</div>")
                .append("<table style=\"border-width: 1px;border-collapse: collapse;margin: 12px 0;width: 100%;\">\n");
        for (String[] row : rows) {
            html.append("    <tr>\n")
                    .append("        <th style=\"border-width:1px;padding:8px;border-style:solid;background-color:#dedede;text-align:left;width:28%;\">")
                    .append(escape(row[0]))
                    .append("</th>\n")
                    .append("        <td style=\"border-width:1px;padding:8px;border-style:solid;\">")
                    .append(escape(row[1]))
                    .append("</td>\n")
                    .append("    </tr>\n");
        }
        html.append("</table>\n</body>\n</html>");
        return html.toString();
    }

    private static String dash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
