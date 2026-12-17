package com.cmacgm.gbs.rst.api.exercise.scenario.application.sizing;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

import org.junit.jupiter.api.Test;

class SizingMathTests {

    @Test
    void actualHeadcountUsesTeamSetupTenureTotal() {
        assertThat(SizingMath.actualHeadcount(new BigDecimal("11.12")))
                .isEqualByComparingTo("11.12");
        assertThat(SizingMath.actualHeadcount(null)).isEqualByComparingTo("0");
    }

    @Test
    void capacityCreationUsesActualHeadcount() {
        assertThat(SizingMath.capacityCreation(
                new BigDecimal("12.6"), new BigDecimal("12.50"), new BigDecimal("2.055343")))
                .isEqualByComparingTo("-1.955343");
    }

    @Test
    void productSplitCapacitiesAddToTheSummedInputs() {
        BigDecimal manual = SizingMath.capacityCreation(
                new BigDecimal("5.5"), new BigDecimal("4.8"), new BigDecimal("0.72400428560195029"));
        BigDecimal edi = SizingMath.capacityCreation(
                new BigDecimal("4.5"), new BigDecimal("3.9"), new BigDecimal("0.62259524660677634"));
        assertThat(manual).isEqualByComparingTo("-0.024004");
        assertThat(edi).isEqualByComparingTo("-0.022595");
        assertThat(manual.add(edi)).isEqualByComparingTo("-0.046599");
        assertThat(SizingMath.capacityCreation(
                new BigDecimal("10"),
                new BigDecimal("8.7"),
                new BigDecimal("1.34659953220872663")))
                .isEqualByComparingTo("-0.046600");
    }

    @Test
    void capacityCreationStaysEmptyWhenSupportFteUnknown() {
        assertThat(SizingMath.capacityCreation(
                new BigDecimal("12.6"), new BigDecimal("12.50"), null)).isNull();
    }

    @Test
    void dailyHistoryWindowIsSizingMonthMinusTwoThroughSizingMonth() {
        YearMonth sizing = YearMonth.of(2026, 6);
        assertThat(SizingMath.dailyHistoryStart(sizing)).isEqualTo(LocalDate.of(2026, 4, 1));
        assertThat(SizingMath.dailyHistoryEnd(sizing)).isEqualTo(LocalDate.of(2026, 6, 30));
        assertThat(SizingMath.monthlyHistoryMonths(sizing)).containsExactly(
                YearMonth.of(2026, 4), YearMonth.of(2026, 5), YearMonth.of(2026, 6));
    }

    @Test
    void dailyFullPeriodRunsFromFirstActualThroughForecastMonth() {
        YearMonth sizing = YearMonth.of(2026, 6);
        assertThat(SizingMath.dailyFullPeriodStart(sizing, LocalDate.of(2026, 1, 1)))
                .isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(SizingMath.dailyFullPeriodStart(sizing, null))
                .isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(SizingMath.dailyFullPeriodEnd(sizing)).isEqualTo(LocalDate.of(2026, 7, 31));
    }

    @Test
    void monthlyManualVolumeAppliesAutomation() {
        BigDecimal manual = SizingMath.monthlyManualVolume(
                new BigDecimal("1000"),
                new BigDecimal("0.10"),
                BigDecimal.ZERO);
        assertThat(manual).isEqualByComparingTo("900.000000");
    }

    @Test
    void monthlyManualVolumeTreatsMissingCommercialAsZero() {
        BigDecimal manual = SizingMath.monthlyManualVolume(
                new BigDecimal("1000"),
                BigDecimal.ZERO,
                null);
        assertThat(manual).isEqualByComparingTo("1000.000000");
    }

    @Test
    void monthlyManualVolumeAppliesCommercialRatio() {
        BigDecimal manual = SizingMath.monthlyManualVolume(
                new BigDecimal("1000"),
                new BigDecimal("0.10"),
                new BigDecimal("0.05"));
        assertThat(manual).isEqualByComparingTo("945.000000");
    }

    @Test
    void dailyManualVolumeTreatsMissingAdjustmentAsZero() {
        BigDecimal manual = SizingMath.dailyManualVolume(
                new BigDecimal("1000"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                null);
        assertThat(manual).isEqualByComparingTo("1000.000000");
    }

    @Test
    void dailyManualVolumeAppliesCommercialAndDailyAdj() {
        BigDecimal manual = SizingMath.dailyManualVolume(
                new BigDecimal("100"),
                new BigDecimal("0.20"),
                new BigDecimal("0.10"),
                new BigDecimal("0.05"));
        assertThat(manual).isEqualByComparingTo("92.400000");
    }

    @Test
    void nominalHcWithoutOtKeepsFractionalHc() {
        BigDecimal hc = SizingMath.nominalHcWithoutOt(
                new BigDecimal("945"),
                new BigDecimal("120"),
                new BigDecimal("22"),
                new BigDecimal("8"),
                new BigDecimal("0.85"),
                new BigDecimal("0.90"));
        assertThat(hc).isEqualByComparingTo("0.233957");
    }

    @Test
    void backlogEndDoesNotGoNegative() {
        BigDecimal end = SizingMath.backlogEnd(
                BigDecimal.ZERO,
                new BigDecimal("50"),
                new BigDecimal("80"),
                new BigDecimal("10"));
        assertThat(end).isEqualByComparingTo("0.000000");
    }

    @Test
    void overtimeCapacityAcceptsFractionalMinutes() {
        BigDecimal overtime = SizingMath.overtimeCapacity(
                true,
                new BigDecimal("2"),
                new BigDecimal("0.5"),
                new BigDecimal("1"),
                new BigDecimal("1"),
                new BigDecimal("60"));
        assertThat(overtime).isEqualByComparingTo("1");
    }

    @Test
    void standardCapacityRoundsDownLikeExcel() {
        BigDecimal capacity = SizingMath.standardCapacity(
                new BigDecimal("2"),
                new BigDecimal("8"),
                new BigDecimal("0.85"),
                new BigDecimal("0.90"),
                new BigDecimal("120"));
        assertThat(capacity).isEqualByComparingTo("367");
    }
}
