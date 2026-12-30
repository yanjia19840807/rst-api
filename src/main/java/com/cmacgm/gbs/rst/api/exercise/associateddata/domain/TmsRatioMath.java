package com.cmacgm.gbs.rst.api.exercise.associateddata.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * TMS ratio = included TMS volume / period volume.
 *
 * <p>Period volume is the sum of Daily actuals when every calendar date in
 * {@code [tmsFrom, tmsTo]} has a non-null Daily {@code actualVolume}. Otherwise
 * the whole period uses monthly daily average: latest {@code n} monthly actuals
 * ({@code n = min(3, available)}) divided by those months' calendar days, times
 * the TMS day count. Holes are not filled from Daily.
 */
public final class TmsRatioMath {

    public static final BigDecimal THRESHOLD = new BigDecimal("0.80");
    public static final int MONTHLY_WINDOW = 3;
    public static final String SOURCE_DAILY = "daily";
    public static final String SOURCE_MONTHLY_AVERAGE = "monthly-average";
    public static final String REASON_OK = "ok";
    public static final String REASON_INCOMPLETE_COVERAGE = "incomplete-coverage";
    public static final String REASON_BELOW_THRESHOLD = "below-threshold";
    public static final String REASON_DAILY_VOLUME_ZERO = "daily-volume-zero";
    public static final String REASON_MONTHLY_VOLUME_MISSING = "monthly-volume-missing";
    public static final String REASON_MONTHLY_VOLUME_ZERO = "monthly-volume-zero";

    private static final int RATIO_SCALE = 6;
    private static final int VOLUME_SCALE = 12;

    private TmsRatioMath() {
    }

    /**
     * Computes TMS ratio for a SYSTEM baseline TMS period.
     *
     * @param tmsFrom inclusive period start
     * @param tmsTo inclusive period end
     * @param daily daily volume rows (any window; filtered to the period)
     * @param monthly monthly volume rows; latest {@link #MONTHLY_WINDOW} used on fallback
     * @param tmsVolumeSum sum of included TMS {@code processedVolume}
     * @return comparison
     */
    public static Result compute(
            LocalDate tmsFrom,
            LocalDate tmsTo,
            List<ExerciseVolumeDailyInput> daily,
            List<ExerciseVolumeMonthlyInput> monthly,
            BigDecimal tmsVolumeSum) {
        BigDecimal tmsSum = tmsVolumeSum == null ? BigDecimal.ZERO : tmsVolumeSum;
        Set<LocalDate> datesWithData = new HashSet<>();
        BigDecimal dailySum = BigDecimal.ZERO;
        if (daily != null) {
            for (ExerciseVolumeDailyInput row : daily) {
                if (row == null || row.getVolumeDate() == null || row.getActualVolume() == null) {
                    continue;
                }
                LocalDate date = row.getVolumeDate();
                if (date.isBefore(tmsFrom) || date.isAfter(tmsTo)) {
                    continue;
                }
                datesWithData.add(date);
                dailySum = dailySum.add(row.getActualVolume());
            }
        }

        List<String> missingDates = new ArrayList<>();
        int missingCount = 0;
        for (LocalDate date = tmsFrom; !date.isAfter(tmsTo); date = date.plusDays(1)) {
            if (datesWithData.contains(date)) {
                continue;
            }
            missingCount++;
            missingDates.add(date.toString());
        }
        if (missingCount == 0) {
            return fromDaily(tmsSum, dailySum);
        }
        return fromMonthlyAverage(tmsFrom, tmsTo, monthly, tmsSum, missingCount, missingDates);
    }

    private static Result fromDaily(BigDecimal tmsSum, BigDecimal dailySum) {
        if (dailySum.compareTo(BigDecimal.ZERO) == 0) {
            return new Result(
                    false,
                    REASON_DAILY_VOLUME_ZERO,
                    null,
                    tmsSum,
                    dailySum,
                    0,
                    List.of(),
                    SOURCE_DAILY,
                    0);
        }
        return ratioResult(tmsSum, dailySum, SOURCE_DAILY, 0, 0, List.of());
    }

    private static Result fromMonthlyAverage(
            LocalDate tmsFrom,
            LocalDate tmsTo,
            List<ExerciseVolumeMonthlyInput> monthly,
            BigDecimal tmsSum,
            int missingCount,
            List<String> missingDates) {
        List<ExerciseVolumeMonthlyInput> window = latestMonths(monthly);
        if (window.isEmpty()) {
            return new Result(
                    false,
                    REASON_MONTHLY_VOLUME_MISSING,
                    null,
                    tmsSum,
                    BigDecimal.ZERO,
                    missingCount,
                    List.copyOf(missingDates),
                    SOURCE_MONTHLY_AVERAGE,
                    0);
        }
        BigDecimal monthSum = BigDecimal.ZERO;
        int calendarDays = 0;
        for (ExerciseVolumeMonthlyInput row : window) {
            monthSum = monthSum.add(row.getActualVolume());
            calendarDays += YearMonth.from(row.getMonth()).lengthOfMonth();
        }
        if (monthSum.compareTo(BigDecimal.ZERO) == 0 || calendarDays == 0) {
            return new Result(
                    false,
                    REASON_MONTHLY_VOLUME_ZERO,
                    null,
                    tmsSum,
                    BigDecimal.ZERO,
                    missingCount,
                    List.copyOf(missingDates),
                    SOURCE_MONTHLY_AVERAGE,
                    window.size());
        }
        long tmsDays = ChronoUnit.DAYS.between(tmsFrom, tmsTo) + 1;
        BigDecimal periodVolume = monthSum
                .multiply(BigDecimal.valueOf(tmsDays))
                .divide(BigDecimal.valueOf(calendarDays), VOLUME_SCALE, RoundingMode.HALF_UP);
        return ratioResult(
                tmsSum, periodVolume, SOURCE_MONTHLY_AVERAGE, window.size(), missingCount, missingDates);
    }

    private static Result ratioResult(
            BigDecimal tmsSum,
            BigDecimal periodVolume,
            String source,
            int monthlyMonthCount,
            int missingCount,
            List<String> missingDates) {
        BigDecimal ratio = tmsSum.divide(periodVolume, RATIO_SCALE, RoundingMode.HALF_UP);
        boolean passed = ratio.compareTo(THRESHOLD) >= 0;
        return new Result(
                passed,
                passed ? REASON_OK : REASON_BELOW_THRESHOLD,
                ratio,
                tmsSum,
                periodVolume,
                missingCount,
                List.copyOf(missingDates),
                source,
                monthlyMonthCount);
    }

    private static List<ExerciseVolumeMonthlyInput> latestMonths(List<ExerciseVolumeMonthlyInput> monthly) {
        if (monthly == null || monthly.isEmpty()) {
            return List.of();
        }
        return monthly.stream()
                .filter(row -> row != null && row.getMonth() != null && row.getActualVolume() != null)
                .sorted(Comparator.comparing(ExerciseVolumeMonthlyInput::getMonth).reversed())
                .limit(MONTHLY_WINDOW)
                .toList();
    }

    /**
     * @param passed whether the check succeeded
     * @param reason skip or comparison outcome
     * @param ratio TMS / period volume when computable
     * @param tmsVolumeSum included TMS volume
     * @param dailyVolumeSum period volume actually used as the denominator
     * @param missingDateCount dates in the period without Daily actuals
     * @param missingDates dates in the period without Daily actuals
     * @param denominatorSource {@link #SOURCE_DAILY} or {@link #SOURCE_MONTHLY_AVERAGE}
     * @param monthlyMonthCount months used for the monthly average, else 0
     */
    public record Result(
            boolean passed,
            String reason,
            BigDecimal ratio,
            BigDecimal tmsVolumeSum,
            BigDecimal dailyVolumeSum,
            int missingDateCount,
            List<String> missingDates,
            String denominatorSource,
            int monthlyMonthCount) {
        public Result {
            tmsVolumeSum = tmsVolumeSum == null ? BigDecimal.ZERO : tmsVolumeSum;
            dailyVolumeSum = dailyVolumeSum == null ? BigDecimal.ZERO : dailyVolumeSum;
            missingDates = missingDates == null ? List.of() : List.copyOf(missingDates);
            denominatorSource = denominatorSource == null ? SOURCE_DAILY : denominatorSource;
        }
    }
}
