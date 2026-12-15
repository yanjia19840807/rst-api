package com.cmacgm.gbs.rst.api.timesheet.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import com.cmacgm.gbs.rst.api.security.RstRoles;
import com.cmacgm.gbs.rst.api.sourcedata.application.CenterSourceService;
import com.cmacgm.gbs.rst.api.timesheet.domain.TimesheetSyncErrorCode;
import org.springframework.http.HttpStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class TimesheetSharePointSyncTests {

    @Mock
    private TimesheetSyncService syncService;

    @Mock
    private CenterSourceService centerSources;

    private TimesheetSyncAdminService admin;

    @BeforeEach
    void setUp() {
        admin = new TimesheetSyncAdminService(
                null, null, null, syncService, null, null, Clock.systemUTC(), centerSources);
        lenient().when(centerSources.requireSyncCenters(any(), any())).thenAnswer(invocation -> {
            List<String> requested = invocation.getArgument(1);
            if (requested == null || requested.isEmpty()) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        TimesheetSyncErrorCode.INVALID_HEADER.code(),
                        "Select at least one center.");
            }
            return Set.copyOf(requested);
        });
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsLocalTransformationHead() {
        assertThatThrownBy(() -> admin.startSharePointSync(
                principal(RstRoles.LOCAL_TRANSFORMATION_HEAD), List.of("DAILY", "MONTHLY"), List.of("GBS CHINA")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("limited to ADMIN");
        assertThat(admin.sharePointSyncStatus(principal(RstRoles.ADMIN)).running()).isFalse();
    }

    @Test
    void runsDailyThenMonthlyAsTheSignedInUser() throws Exception {
        CountDownLatch both = new CountDownLatch(2);
        AtomicReference<Object> seenPrincipal = new AtomicReference<>();
        when(syncService.syncFromSharePoint(anyString(), eq(true), any())).thenAnswer(invocation -> {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            seenPrincipal.set(authentication == null ? null : authentication.getPrincipal());
            both.countDown();
            return List.of();
        });
        RstPrincipal adminUser = principal(RstRoles.ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(adminUser, null, List.of()));

        assertThat(admin.startSharePointSync(adminUser, List.of("MONTHLY", "DAILY"), List.of("GBS CHINA")).running())
                .isTrue();

        assertThat(both.await(5, TimeUnit.SECONDS)).isTrue();
        waitUntilStopped(adminUser);
        assertThat(seenPrincipal.get()).isEqualTo(adminUser);
    }

    @Test
    void rejectsASecondStartWhileTheFirstIsRunning() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(syncService.syncFromSharePoint(anyString(), eq(true), any())).thenAnswer(invocation -> {
            entered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return List.of();
        });
        RstPrincipal adminUser = principal(RstRoles.ADMIN);
        admin.startSharePointSync(adminUser, List.of("DAILY"), List.of("GBS CHINA"));
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> admin.startSharePointSync(adminUser, List.of("MONTHLY"), List.of("GBS CHINA")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("already running");

        release.countDown();
        waitUntilStopped(adminUser);
    }

    @Test
    void runsOnlyTheSelectedKind() throws Exception {
        CountDownLatch monthly = new CountDownLatch(1);
        when(syncService.syncFromSharePoint(eq("MONTHLY"), eq(true), eq(Set.of("GBS CHINA")))).thenAnswer(invocation -> {
            monthly.countDown();
            return List.of();
        });
        RstPrincipal adminUser = principal(RstRoles.ADMIN);

        admin.startSharePointSync(adminUser, List.of("monthly"), List.of("GBS CHINA"));

        assertThat(monthly.await(5, TimeUnit.SECONDS)).isTrue();
        waitUntilStopped(adminUser);
        verify(syncService).syncFromSharePoint("MONTHLY", true, Set.of("GBS CHINA"));
        verify(syncService, never()).syncFromSharePoint(eq("DAILY"), eq(true), any());
    }

    @Test
    void rejectsAnEmptySelection() {
        assertThatThrownBy(() -> admin.startSharePointSync(principal(RstRoles.ADMIN), List.of(), List.of("GBS CHINA")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Select Daily, Monthly, or both.");
        assertThatThrownBy(() -> admin.startSharePointSync(
                principal(RstRoles.ADMIN), List.of("DAILY"), List.of()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Select at least one center.");
    }

    private void waitUntilStopped(RstPrincipal principal) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            if (!admin.sharePointSyncStatus(principal).running()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("SharePoint sync still running");
    }

    private static RstPrincipal principal(String role) {
        return new RstPrincipal(role + "-1", role, role.toLowerCase() + "@cma-cgm.com", Set.of(role), Set.of(), "SHA");
    }
}
