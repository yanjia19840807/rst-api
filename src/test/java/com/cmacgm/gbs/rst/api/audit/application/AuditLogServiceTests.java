package com.cmacgm.gbs.rst.api.audit.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.api.dto.AuditEventRow;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.audit.domain.AuditEvent;
import com.cmacgm.gbs.rst.api.audit.persistence.AuditEventRepository;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.paging.PageResponse;
import com.cmacgm.gbs.rst.api.delegation.persistence.DelegationRepository;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterDomainHeadRepository;
import com.cmacgm.gbs.rst.api.domainhead.persistence.CenterLthRepository;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.exercise.persistence.RstExerciseRepository;
import com.cmacgm.gbs.rst.api.supportcategory.persistence.SupportCategoryRepository;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.timesheet.persistence.SourceSnapshotRepository;
import com.cmacgm.gbs.rst.api.tms.persistence.TmsSessionRepository;
import com.cmacgm.gbs.rst.api.toolkit.persistence.ToolkitRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

class AuditLogServiceTests {

    private static final Instant NOW = Instant.parse("2026-08-28T10:00:00Z");

    @Test
    void omittedDatesStayOpenAndUnknownActionsAreRejected() {
        AuditLogQuery query = AuditLogQuery.resolve(null, null, null, null, "  Ann%  ", 0, 100);

        assertThat(query.from()).isNull();
        assertThat(query.to()).isNull();
        assertThat(query.person()).isEqualTo("Ann%");
        assertThat(query.likePattern()).isEqualTo("%ann\\%%");
        assertThat(query.page()).isEqualTo(1);
        assertThat(query.pageSize()).isEqualTo(10);
        assertThat(AuditLogQuery.resolve(NOW, null, null, null, null, 1, 10).to()).isNull();
        assertThat(AuditLogQuery.resolve(null, NOW, null, null, null, 1, 10).from()).isNull();
        assertThat(AuditLogQuery.resolve(null, NOW, null, null, null, 1, 10).to()).isEqualTo(NOW);
        assertThat(AuditLogQuery.resolve(null, null, "exercise", null, null, 2, 25).entityType())
                .isEqualTo(AuditEntityType.EXERCISE);
        assertThatThrownBy(() -> AuditLogQuery.resolve(null, null, null, "NOPE", null, 1, 10))
                .isInstanceOf(ApiException.class)
                .hasMessage("Unknown audit action.");
        assertThatThrownBy(() -> AuditLogQuery.resolve(NOW, NOW.minusSeconds(1), null, null, null, 1, 10))
                .isInstanceOf(ApiException.class)
                .hasMessage("The end is before the start.");
    }

    @Test
    void searchUsesTheExerciseCodeAndFallsBackToTheStoredPosition() {
        UUID exerciseId = UUID.randomUUID();
        AuditEvent approved = AuditEvent.record(
                AuditEntityType.EXERCISE,
                exerciseId,
                AuditAction.APPROVE,
                "sub1",
                "Subject One",
                "del1",
                "Delegate One",
                null,
                NOW.minusSeconds(30));
        AuditEvent revoked = AuditEvent.record(
                AuditEntityType.DELEGATION,
                UUID.randomUUID(),
                AuditAction.REVOKE,
                "sub1",
                "Subject One",
                "sub1",
                "Subject One",
                "POS-9",
                NOW.minusSeconds(10));
        RstExercise exercise = mock(RstExercise.class);
        when(exercise.getId()).thenReturn(exerciseId);
        when(exercise.getExerciseCode()).thenReturn("RST-100");

        AuditEventRepository events = mock(AuditEventRepository.class);
        RstExerciseRepository exercises = mock(RstExerciseRepository.class);
        when(events.findAll(anySpecification(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(revoked, approved)));
        when(exercises.findAllById(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(exercise));

        AuditLogService service = new AuditLogService(
                events,
                mock(TmsSessionRepository.class),
                exercises,
                mock(ToolkitRepository.class),
                mock(SourceSnapshotRepository.class),
                mock(CenterLthRepository.class),
                mock(CenterDomainHeadRepository.class),
                mock(SupportCategoryRepository.class),
                mock(DelegationRepository.class));

        PageResponse<AuditEventRow> page = service.search(null, null, null, null, null, 1, 10);

        assertThat(page.items()).extracting(AuditEventRow::objectLabel).containsExactly("Position POS-9", "RST-100");
        assertThat(page.items().get(1).actor().subjectName()).isEqualTo("Subject One");
        assertThat(page.items().get(1).actor().actorCcgid()).isEqualTo("del1");
        assertThat(page.items().get(1).action()).isEqualTo("APPROVE");
    }

    @Test
    void storedNameWinsAndADelegationShowsWhoSavedIt() {
        AuditDetail detail = AuditDetail.builder().change("Name", "Old", "New").build();
        AuditEvent renamed = AuditEvent.record(
                AuditEntityType.TOOLKIT, UUID.randomUUID(), AuditAction.UPDATE,
                "sub1", "Subject One", "sub1", "Subject One", null, NOW).describe("New", detail);
        AuditEvent assigned = AuditEvent.record(
                AuditEntityType.DELEGATION, UUID.randomUUID(), AuditAction.CREATE,
                "sub1", "Subject One", "adm1", "Admin One", "POS-9", NOW);
        AuditEventRepository events = mock(AuditEventRepository.class);
        ToolkitRepository toolkits = mock(ToolkitRepository.class);
        when(events.findAll(anySpecification(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(renamed, assigned)));

        List<AuditEventRow> rows = service(events, toolkits, mock(SourceSnapshotRepository.class))
                .search(null, null, null, null, null, 1, 10).items();

        assertThat(rows.get(0).objectLabel()).isEqualTo("New");
        assertThat(rows.get(0).detail()).isEqualTo(detail);
        assertThat(rows.get(1).actor().actorCcgid()).isEqualTo("adm1");
        assertThat(rows.get(1).actor().delegated()).isFalse();
        verifyNoInteractions(toolkits);
    }

    @Test
    void aSyncShowsItsCurrentResult() {
        UUID done = UUID.randomUUID();
        UUID failed = UUID.randomUUID();
        List<SourceSnapshot> runs = List.of(
                run(done, "SHARED_KPI", "ACTIVE", 12, null), run(failed, "DAILY", "FAILED", null, "Bad header"));
        List<AuditEvent> rows = List.of(sync(done), sync(failed), sync(UUID.randomUUID()));
        AuditEventRepository events = mock(AuditEventRepository.class);
        SourceSnapshotRepository snapshots = mock(SourceSnapshotRepository.class);
        when(events.findAll(anySpecification(), any(Pageable.class))).thenReturn(new PageImpl<>(rows));
        when(snapshots.findAllById(any())).thenReturn(runs);

        assertThat(service(events, mock(ToolkitRepository.class), snapshots)
                .search(null, null, null, null, null, 1, 10).items())
                .extracting(row -> row.detail() == null ? null : row.detail().note())
                .containsExactly("SKPI: Completed, 12 rows.", "Timesheet Daily: Failed: Bad header", null);
    }

    private static AuditEvent sync(UUID id) {
        return AuditEvent.record(
                AuditEntityType.TIMESHEET_SYNC, id, AuditAction.CREATE,
                "adm1", "Admin One", "adm1", "Admin One", null, NOW);
    }

    private static SourceSnapshot run(UUID id, String kind, String status, Integer rows, String error) {
        SourceSnapshot run = mock(SourceSnapshot.class);
        when(run.getId()).thenReturn(id);
        when(run.getKind()).thenReturn(kind);
        when(run.getStatus()).thenReturn(status);
        when(run.getRowCount()).thenReturn(rows);
        when(run.getErrorMessage()).thenReturn(error);
        return run;
    }

    private static AuditLogService service(
            AuditEventRepository events, ToolkitRepository toolkits, SourceSnapshotRepository snapshots) {
        return new AuditLogService(
                events,
                mock(TmsSessionRepository.class),
                mock(RstExerciseRepository.class),
                toolkits,
                snapshots,
                mock(CenterLthRepository.class),
                mock(CenterDomainHeadRepository.class),
                mock(SupportCategoryRepository.class),
                mock(DelegationRepository.class));
    }

    @SuppressWarnings("unchecked")
    private static Specification<AuditEvent> anySpecification() {
        return any(Specification.class);
    }
}
