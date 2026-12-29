package com.cmacgm.gbs.rst.api.audit.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail.Change;
import org.junit.jupiter.api.Test;

class AuditDetailTests {

    @Test
    void equalValuesAreNotAChange() {
        assertThat(AuditDetail.builder()
                .change("Shrinkage", new BigDecimal("0.10"), new BigDecimal("0.1000"))
                .change("Name", " Desk ", "Desk")
                .change("Remark", null, " ")
                .build()).isNull();
        assertThat(AuditDetail.ofNote(" ")).isNull();
    }

    @Test
    void valuesAreWrittenForReading() {
        AuditDetail detail = AuditDetail.builder()
                .change("Quantity", new BigDecimal("2.500"), BigDecimal.ZERO)
                .change("Included", true, false)
                .note("First.")
                .note("Second.")
                .build();

        assertThat(detail.changes()).containsExactly(
                new Change("Quantity", "2.5", "0"), new Change("Included", "Yes", "No"));
        assertThat(detail.note()).isEqualTo("First. Second.");
    }

    @Test
    void membersShowOnlyWhatWasAddedOrRemoved() {
        assertThat(AuditDetail.builder()
                .members("Countries", List.of("France", "Spain"), List.of("Spain", "Italy"))
                .build().changes())
                .containsExactly(
                        new Change("Countries added", null, "Italy"),
                        new Change("Countries removed", "France", null));
    }

    @Test
    void longListsAndTextAreShortened() {
        assertThat(AuditDetail.list(IntStream.range(0, 23).mapToObj(String::valueOf).toList()))
                .endsWith("19 and 3 more");
        assertThat(AuditDetail.ofNote("x".repeat(5000)).note()).hasSize(1000).endsWith("…");
    }
}
