package com.cmacgm.gbs.rst.api.exercise.submission.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import com.cmacgm.gbs.rst.api.timesheet.api.dto.TimesheetAlignmentView;
import com.cmacgm.gbs.rst.api.timesheet.application.TimesheetAlignment;
import org.junit.jupiter.api.Test;

class SubmissionSummaryExcelServiceTests {

    private static final TimesheetAlignment.Key KEY = new TimesheetAlignment.Key("CMA", "INMAA", "IN");

    @Test
    void alignmentLabelSeparatesOutOfScopeFromMissingKpiLines() {
        assertThat(label(false, Map.of())).isEqualTo("Out of scope");
        assertThat(label(true, Map.of())).isEqualTo("Structural drift");
        assertThat(label(true, Map.of(KEY, BigDecimal.ONE))).isEqualTo("Aligned");
        assertThat(SubmissionSummaryExcelService.alignmentLabel(null)).isEmpty();
    }

    private static String label(boolean scopePresent, Map<TimesheetAlignment.Key, BigDecimal> currentHc) {
        return SubmissionSummaryExcelService.alignmentLabel(TimesheetAlignmentView.from(
                TimesheetAlignment.evaluate(scopePresent, null, List.of(KEY), currentHc)));
    }
}
