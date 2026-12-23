package com.cmacgm.gbs.rst.api.exercise.associateddata.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.DailyVolumeRequest;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.MonthlyVolumeRequest;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.SlotVolumeRequest;

class VolumeInputValidatorTests {

    private final VolumeInputValidator validator = new VolumeInputValidator();

    @Test
    void monthlyImportRejectsEmptyFile() {
        assertThatThrownBy(() -> validator.validateMonthlyImportRows(List.of(), LocalDate.of(2026, 9, 1)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("no monthly rows");
    }

    @Test
    void monthlyImportRejectsBlankActual() {
        assertThatThrownBy(() -> validator.validateMonthlyImportRows(
                        List.of(new MonthlyVolumeRequest("2026-01", null, null)),
                        LocalDate.of(2026, 9, 1)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("actualVolume is required");
    }

    @Test
    void monthlyImportRejectsFileGap() {
        assertThatThrownBy(() -> validator.validateMonthlyImportRows(
                        List.of(
                                new MonthlyVolumeRequest("2026-01", BigDecimal.ONE, null),
                                new MonthlyVolumeRequest("2026-03", BigDecimal.ONE, null)),
                        LocalDate.of(2026, 9, 1)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Monthly volumes must be continuous")
                .hasMessageContaining("Missing months: 2026-02");
    }

    @Test
    void monthlyUnionRejectsDisconnectedToolkitIsland() {
        assertThatThrownBy(() -> validator.requireContinuousMonthUnion(
                        List.of(YearMonth.of(2026, 5)),
                        List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("overlap or adjoin existing Toolkit months")
                .hasMessageContaining("Missing months: 2026-04");
    }

    @Test
    void monthlyUnionAllowsAdjacentExtension() {
        validator.requireContinuousMonthUnion(
                List.of(YearMonth.of(2026, 4), YearMonth.of(2026, 5)),
                List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3)));
    }

    @Test
    void monthlyUnionAllowsOverlap() {
        validator.requireContinuousMonthUnion(
                List.of(YearMonth.of(2026, 2), YearMonth.of(2026, 3)),
                List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3)));
    }

    @Test
    void monthlyImportAllowsMoreThan36MonthsBeforeSizing() {
        validator.validateMonthlyImportRows(
                months("2023-09", "2026-09"),
                LocalDate.of(2026, 9, 1));
    }

    @Test
    void monthlyImportStillRejectsMonthAfterSizing() {
        assertThatThrownBy(() -> validator.validateMonthlyImportRows(
                        List.of(new MonthlyVolumeRequest("2026-10", BigDecimal.ONE, null)),
                        LocalDate.of(2026, 9, 1)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("after the sizing month");
    }

    @Test
    void monthlyUnionAllowsHealingExistingToolkitGap() {
        validator.requireContinuousMonthUnion(
                List.of(YearMonth.of(2026, 2)),
                List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 3)));
    }

    @Test
    void dailyImportRejectsEmptyFile() {
        assertThatThrownBy(() -> validator.validateDailyImportRows(List.of(), LocalDate.of(2026, 9, 1)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("no daily rows");
    }

    @Test
    void dailyImportAllowsDateBefore36MonthWindow() {
        validator.validateDailyImportRows(
                List.of(new DailyVolumeRequest(LocalDate.of(2023, 9, 30), BigDecimal.ONE, null)),
                LocalDate.of(2026, 9, 1));
    }

    @Test
    void dailyUnionRejectsDisconnectedToolkitIsland() {
        assertThatThrownBy(() -> validator.requireContinuousDateUnion(
                        List.of(LocalDate.of(2026, 6, 3)),
                        List.of(LocalDate.of(2026, 6, 1))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("overlap or adjoin existing Toolkit dates")
                .hasMessageContaining("Missing dates: 2026-06-02");
    }

    @Test
    void planSlotImportInfersOneWeekFromCompleteFile() {
        List<SlotVolumeRequest> rows = days(LocalDate.of(2026, 6, 1), 7);
        SlotImportPlan plan = validator.planSlotImport(rows);
        assertThat(plan.startDate()).isEqualTo(LocalDate.of(2026, 6, 1));
        assertThat(plan.weeks()).isEqualTo((short) 1);
        assertThat(plan.fileRowCount()).isEqualTo(48 * 7);
        assertThat(plan.paddedCount()).isEqualTo(0);
        assertThat(plan.blankVolumeCount()).isEqualTo(0);
        assertThat(plan.totalSlots()).isEqualTo(48 * 7);
    }

    @Test
    void planSlotImportRejectsPartialWeek() {
        List<SlotVolumeRequest> rows = days(LocalDate.of(2026, 6, 1), 3);
        assertThatThrownBy(() -> validator.planSlotImport(rows))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("whole number of weeks")
                .hasMessageContaining("3 days");
    }

    @Test
    void planSlotImportRejectsBlankActual() {
        List<SlotVolumeRequest> rows = days(LocalDate.of(2026, 6, 1), 1);
        SlotVolumeRequest first = rows.get(0);
        rows.set(0, new SlotVolumeRequest(first.slotStartAt(), first.slotEndAt(), null));
        assertThatThrownBy(() -> validator.planSlotImport(rows))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("actualVolume is required");
    }

    @Test
    void planSlotImportAllowsZeroActual() {
        List<SlotVolumeRequest> rows = days(LocalDate.of(2026, 6, 1), 7);
        for (int i = 0; i < rows.size(); i++) {
            SlotVolumeRequest row = rows.get(i);
            rows.set(i, new SlotVolumeRequest(row.slotStartAt(), row.slotEndAt(), BigDecimal.ZERO));
        }
        SlotImportPlan plan = validator.planSlotImport(rows);
        assertThat(plan.fileRowCount()).isEqualTo(48 * 7);
        assertThat(plan.blankVolumeCount()).isEqualTo(0);
    }

    @Test
    void planSlotImportRejectsDateGap() {
        List<SlotVolumeRequest> rows = new ArrayList<>();
        rows.addAll(days(LocalDate.of(2026, 6, 1), 1));
        rows.addAll(days(LocalDate.of(2026, 6, 3), 1));
        assertThatThrownBy(() -> validator.planSlotImport(rows))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Dates must be continuous");
    }

    @Test
    void planSlotImportRejectsMissingIntraDaySlot() {
        List<SlotVolumeRequest> rows = days(LocalDate.of(2026, 6, 1), 1);
        rows.remove(1);
        assertThatThrownBy(() -> validator.planSlotImport(rows))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("missing");
    }

    @Test
    void planSlotImportRejectsMoreThanTwelveWeeks() {
        List<SlotVolumeRequest> rows = days(LocalDate.of(2026, 6, 1), 13 * 7);
        assertThatThrownBy(() -> validator.planSlotImport(rows))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("cannot exceed 12 weeks");
    }

    private static List<MonthlyVolumeRequest> months(String from, String to) {
        YearMonth start = YearMonth.parse(from);
        YearMonth end = YearMonth.parse(to);
        List<MonthlyVolumeRequest> rows = new ArrayList<>();
        for (YearMonth cursor = start; !cursor.isAfter(end); cursor = cursor.plusMonths(1)) {
            rows.add(new MonthlyVolumeRequest(cursor.toString(), BigDecimal.ONE, null));
        }
        return rows;
    }

    private static List<SlotVolumeRequest> days(LocalDate start, int count) {
        List<SlotVolumeRequest> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            for (VolumeTrainWindows.SlotBound bound : VolumeTrainWindows.dayBounds(start.plusDays(i))) {
                rows.add(new SlotVolumeRequest(bound.start(), bound.end(), BigDecimal.ONE));
            }
        }
        return rows;
    }
}
