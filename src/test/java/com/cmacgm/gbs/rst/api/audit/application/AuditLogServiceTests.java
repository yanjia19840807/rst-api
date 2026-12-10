package com.cmacgm.gbs.rst.api.audit.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.audit.api.dto.AuditEventRow;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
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

    @SuppressWarnings("unchecked")
    private static Specification<AuditEvent> anySpecification() {
        return any(Specification.class);
    }
}
