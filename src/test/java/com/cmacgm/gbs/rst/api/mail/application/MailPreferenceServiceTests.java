package com.cmacgm.gbs.rst.api.mail.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.mail.domain.MailPreference;
import com.cmacgm.gbs.rst.api.mail.domain.MailType;
import com.cmacgm.gbs.rst.api.mail.persistence.MailPreferenceRepository;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import org.junit.jupiter.api.Test;

class MailPreferenceServiceTests {

    private final AuditRecorder audits = mock(AuditRecorder.class);

    @Test
    void missingRowMeansDisabled() {
        MailPreferenceService service = new MailPreferenceService(emptyRepo(), ccgid -> null, audits);

        assertThat(service.isEnabled("S1", MailType.WORKFLOW)).isFalse();
    }

    @Test
    void mailIsSentOnceTheUserSwitchesItOn() {
        MailPreference row = MailPreference.of("S1", MailType.WORKFLOW.id(), false);
        MailPreferenceService service = new MailPreferenceService(repoWith(row), ccgid -> null, audits);
        RstPrincipal principal = new RstPrincipal(
                "S1", "Yang", "s1@dev.local", Set.of("SUPERVISOR"), Set.of(), "KL");

        service.save(principal, new MailPreferenceService.PreferenceUpdate(
                List.of(new MailPreferenceService.TypeUpdate(MailType.WORKFLOW.id(), true))));

        assertThat(service.isEnabled("S1", MailType.WORKFLOW)).isTrue();
    }

    @Test
    void savedOffIsHonored() {
        MailPreference row = MailPreference.of("S1", MailType.WORKFLOW.id(), false);
        MailPreferenceService service = new MailPreferenceService(repoWith(row), ccgid -> "s1@timesheet.local", audits);

        assertThat(service.isEnabled("s1", MailType.WORKFLOW)).isFalse();
    }

    @Test
    void supervisorDefaultsAllOutcomeTypesOff() {
        MailPreferenceService service = new MailPreferenceService(emptyRepo(), ccgid -> "s1@timesheet.local", audits);
        RstPrincipal principal = new RstPrincipal(
                "S1", "Yang", "s1@dev.local", Set.of("SUPERVISOR"), Set.of(), "KL");

        MailPreferenceService.PreferenceView view = service.current(principal);

        assertThat(view.email()).isEqualTo("s1@timesheet.local");
        assertThat(view.emailMissing()).isFalse();
        assertThat(view.types()).extracting(MailPreferenceService.TypeView::enabled).containsOnly(false);
        assertThat(view.types()).extracting(MailPreferenceService.TypeView::id)
                .containsExactly("workflow.notification");
    }

    @Test
    void adminSeesTimesheetEmailAndSyncFailedType() {
        MailPreferenceService service = new MailPreferenceService(emptyRepo(), ccgid -> "admin@timesheet.local", audits);
        RstPrincipal principal = new RstPrincipal(
                "ADMIN001", "Admin", "admin@dev.local", Set.of("ADMIN"), Set.of(), "GBS INDIA");

        MailPreferenceService.PreferenceView view = service.current(principal);

        assertThat(view.role()).isEqualTo("ADMIN");
        assertThat(view.email()).isEqualTo("admin@timesheet.local");
        assertThat(view.types()).extracting(MailPreferenceService.TypeView::id)
                .containsExactly("timesheet.sync.failed");
    }

    @Test
    void missingTimesheetEmailIsFlagged() {
        MailPreferenceService service = new MailPreferenceService(emptyRepo(), ccgid -> null, audits);
        RstPrincipal principal = new RstPrincipal(
                "S1", "Yang", "s1@dev.local", Set.of("SUPERVISOR"), Set.of(), "KL");

        MailPreferenceService.PreferenceView view = service.current(principal);

        assertThat(view.email()).isEmpty();
        assertThat(view.emailMissing()).isTrue();
    }

    @Test
    void delegatedCallerCannotChangePreferences() {
        MailPreferenceService service = new MailPreferenceService(emptyRepo(), ccgid -> null, audits);
        RstPrincipal principal = new RstPrincipal(
                "S1",
                "Yang",
                "s1@dev.local",
                Set.of("SUPERVISOR"),
                Set.of(),
                "KL",
                "A1",
                "Actor",
                UUID.randomUUID());

        assertThatThrownBy(() -> service.current(principal)).isInstanceOf(ApiException.class);
    }

    @Test
    void onlyAChangedPreferenceIsRecorded() {
        MailPreferenceService service = new MailPreferenceService(emptyRepo(), ccgid -> null, audits);
        RstPrincipal principal = new RstPrincipal(
                "S1", "Yang", "s1@dev.local", Set.of("SUPERVISOR"), Set.of(), "KL");
        var on = new MailPreferenceService.PreferenceUpdate(
                List.of(new MailPreferenceService.TypeUpdate(MailType.WORKFLOW.id(), true)));

        service.save(principal, on);
        service.save(principal, on);

        verify(audits).recordCurrent(
                AuditObject.mailPreference("S1"),
                AuditAction.UPDATE,
                AuditDetail.builder().change(MailType.WORKFLOW.label(), "Off", "On").build());
        verifyNoMoreInteractions(audits);
    }

    private static MailPreferenceRepository emptyRepo() {
        return repoWith();
    }

    private static MailPreferenceRepository repoWith(MailPreference... rows) {
        List<MailPreference> store = new ArrayList<>(List.of(rows));
        return (MailPreferenceRepository) Proxy.newProxyInstance(
                MailPreferenceRepository.class.getClassLoader(),
                new Class<?>[] {MailPreferenceRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findById" -> {
                        MailPreference.Pk id = (MailPreference.Pk) args[0];
                        yield store.stream()
                                .filter(row -> row.getCcgid().equalsIgnoreCase(id.getCcgid())
                                        && row.getMailType().equals(id.getMailType()))
                                .findFirst();
                    }
                    case "findByIdCcgidIgnoreCase" -> {
                        String ccgid = (String) args[0];
                        yield store.stream()
                                .filter(row -> row.getCcgid().equalsIgnoreCase(ccgid))
                                .toList();
                    }
                    case "save" -> {
                        MailPreference incoming = (MailPreference) args[0];
                        store.removeIf(row ->
                                row.getCcgid().equalsIgnoreCase(incoming.getCcgid())
                                        && row.getMailType().equals(incoming.getMailType()));
                        store.add(incoming);
                        yield incoming;
                    }
                    default -> throw new AssertionError("Unexpected " + method.getName());
                });
    }
}
