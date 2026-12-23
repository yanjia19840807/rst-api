package com.cmacgm.gbs.rst.api.exercise.associateddata.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.DailyVolumeRequest;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.MonthlyVolumeRequest;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.SlotVolumeRequest;
import com.cmacgm.gbs.rst.api.common.error.ApiException;

/**
 * Validates volume input lists for uniqueness, non-negativity, and continuity.
 */
@Component
public class VolumeInputValidator {

    private static final long SLOT_MINUTES = 30;

    public void validateMonthly(List<MonthlyVolumeRequest> request) {
        validateMonthlyShape(request);
    }

    /**
     * Format, uniqueness and non-negativity only (file rows may be sparse).
     */
    public List<YearMonth> validateMonthlyShape(List<MonthlyVolumeRequest> request) {
        List<YearMonth> months = new ArrayList<>();
        if (request == null || request.isEmpty()) {
            return months;
        }
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < request.size(); i++) {
            MonthlyVolumeRequest row = request.get(i);
            String month = row.month() == null ? "" : row.month().trim();
            if (month.isBlank()) {
                fail("volume-month-required", "Row " + (i + 1) + ": month is required (YYYY-MM).");
            }
            YearMonth ym;
            try {
                ym = YearMonth.parse(month);
            } catch (DateTimeParseException ex) {
                fail("volume-month-invalid", "Row " + (i + 1) + ": month must be YYYY-MM.");
                return months;
            }
            if (!seen.add(month)) {
                fail("volume-month-duplicate", "Duplicate month: " + month + ".");
            }
            requireNonNegative(row.actualVolume(), "actualVolume", i);
            months.add(ym);
        }
        return months;
    }

    /**
     * Validates a full monthly series stored on an Exercise.
     */
    public void validateMonthlyForExercise(List<MonthlyVolumeRequest> request, LocalDate sizingMonth) {
        List<YearMonth> months = validateMonthlyShape(request);
        if (request == null || request.isEmpty()) {
            return;
        }
        requireActualVolumes(request);
        requireContinuousMonths(months);
        rejectMonthsAfterSizing(request, sizingMonth);
    }

    /**
     * Monthly Excel: non-empty, every actual filled, months continuous, on or before Sizing Month.
     * Length is not capped at 36 months; forecast send trims the FastAPI payload separately.
     */
    public void validateMonthlyImportRows(List<MonthlyVolumeRequest> request, LocalDate sizingMonth) {
        if (request == null || request.isEmpty()) {
            fail("volume-month-required", "The file has no monthly rows.");
        }
        List<YearMonth> months = validateMonthlyShape(request);
        requireActualVolumes(request);
        requireContinuousMonths(months);
        rejectMonthsAfterSizing(request, sizingMonth);
    }

    /**
     * File ∪ Toolkit months (≤ Sizing Month) must be a single continuous block.
     */
    public void requireContinuousMonthUnion(
            Collection<YearMonth> fileMonths, Collection<YearMonth> toolkitMonths) {
        TreeSet<YearMonth> union = new TreeSet<>();
        if (fileMonths != null) {
            union.addAll(fileMonths);
        }
        if (toolkitMonths != null) {
            union.addAll(toolkitMonths);
        }
        if (union.size() < 2) {
            return;
        }
        YearMonth previous = null;
        for (YearMonth month : union) {
            if (previous != null && !previous.plusMonths(1).equals(month)) {
                fail(
                        "volume-month-toolkit-gap",
                        "Import must overlap or adjoin existing Toolkit months. Missing months: "
                                + formatMissingMonths(union)
                                + ".");
            }
            previous = month;
        }
    }

    private static void rejectMonthsAfterSizing(
            List<MonthlyVolumeRequest> request, LocalDate sizingMonth) {
        YearMonth cutoff = YearMonth.from(sizingMonth);
        for (MonthlyVolumeRequest row : request) {
            YearMonth ym = YearMonth.parse(row.month().trim());
            if (ym.isAfter(cutoff)) {
                fail("volume-month-after-sizing", "Month " + ym + " is after the sizing month and cannot have Actual Volume.");
            }
        }
    }

    private static void requireActualVolumes(List<MonthlyVolumeRequest> request) {
        for (int i = 0; i < request.size(); i++) {
            if (request.get(i).actualVolume() == null) {
                fail("volume-actual-required", "Row " + (i + 1) + ": actualVolume is required.");
            }
        }
    }

    private static void requireContinuousMonths(List<YearMonth> months) {
        if (months.size() < 2) {
            return;
        }
        months.sort(Comparator.naturalOrder());
        for (int i = 1; i < months.size(); i++) {
            if (!months.get(i - 1).plusMonths(1).equals(months.get(i))) {
                fail(
                        "volume-month-gap",
                        "Monthly volumes must be continuous. Missing months: "
                                + formatMissingMonths(months)
                                + ".");
            }
        }
    }

    public void validateDaily(List<DailyVolumeRequest> request) {
        validateDailyShape(request);
    }

    /**
     * Required date, uniqueness and non-negativity only (file rows may be sparse).
     */
    public List<LocalDate> validateDailyShape(List<DailyVolumeRequest> request) {
        List<LocalDate> dates = new ArrayList<>();
        if (request == null || request.isEmpty()) {
            return dates;
        }
        Set<LocalDate> seen = new HashSet<>();
        for (int i = 0; i < request.size(); i++) {
            DailyVolumeRequest row = request.get(i);
            LocalDate date = row.volumeDate();
            if (date == null) {
                fail("volume-date-required", "Row " + (i + 1) + ": volumeDate is required.");
            }
            if (!seen.add(date)) {
                fail("volume-date-duplicate", "Duplicate date: " + date + ".");
            }
            requireNonNegative(row.actualVolume(), "actualVolume", i);
            dates.add(date);
        }
        return dates;
    }

    /**
     * Validates a full daily series stored on an Exercise.
     */
    public void validateDailyForExercise(List<DailyVolumeRequest> request, LocalDate sizingMonth) {
        List<LocalDate> dates = validateDailyShape(request);
        if (request == null || request.isEmpty()) {
            return;
        }
        requireDailyActualVolumes(request);
        requireContinuousDates(dates);
        rejectDatesAfterSizing(request, sizingMonth);
    }

    /**
     * Daily Excel: non-empty, every actual filled, dates continuous, on or before Sizing Month.
     * Length is not capped at 36 months; forecast send trims the FastAPI payload separately.
     */
    public void validateDailyImportRows(List<DailyVolumeRequest> request, LocalDate sizingMonth) {
        if (request == null || request.isEmpty()) {
            fail("volume-date-required", "The file has no daily rows.");
        }
        List<LocalDate> dates = validateDailyShape(request);
        requireDailyActualVolumes(request);
        requireContinuousDates(dates);
        rejectDatesAfterSizing(request, sizingMonth);
    }

    /**
     * File ∪ Toolkit dates (≤ Sizing Month) must be a single continuous block.
     */
    public void requireContinuousDateUnion(
            Collection<LocalDate> fileDates, Collection<LocalDate> toolkitDates) {
        TreeSet<LocalDate> union = new TreeSet<>();
        if (fileDates != null) {
            union.addAll(fileDates);
        }
        if (toolkitDates != null) {
            union.addAll(toolkitDates);
        }
        if (union.size() < 2) {
            return;
        }
        LocalDate previous = null;
        for (LocalDate date : union) {
            if (previous != null && !previous.plusDays(1).equals(date)) {
                fail(
                        "volume-date-toolkit-gap",
                        "Import must overlap or adjoin existing Toolkit dates. Missing dates: "
                                + formatMissingDates(union)
                                + ".");
            }
            previous = date;
        }
    }

    private static void rejectDatesAfterSizing(
            List<DailyVolumeRequest> request, LocalDate sizingMonth) {
        LocalDate cutoff = YearMonth.from(sizingMonth).atEndOfMonth();
        for (DailyVolumeRequest row : request) {
            LocalDate date = row.volumeDate();
            if (date.isAfter(cutoff)) {
                fail("volume-date-after-sizing", "Date " + date + " is after the sizing month and cannot have Actual Volume.");
            }
        }
    }

    private static void requireDailyActualVolumes(List<DailyVolumeRequest> request) {
        for (int i = 0; i < request.size(); i++) {
            if (request.get(i).actualVolume() == null) {
                fail("volume-actual-required", "Row " + (i + 1) + ": actualVolume is required.");
            }
        }
    }

    private static void requireSlotActualVolumes(List<SlotVolumeRequest> request) {
        for (int i = 0; i < request.size(); i++) {
            if (request.get(i).actualVolume() == null) {
                fail("volume-actual-required", "Row " + (i + 1) + ": actualVolume is required.");
            }
        }
    }

    private static void requireContinuousDates(List<LocalDate> dates) {
        if (dates.size() < 2) {
            return;
        }
        dates.sort(Comparator.naturalOrder());
        for (int i = 1; i < dates.size(); i++) {
            if (!dates.get(i - 1).plusDays(1).equals(dates.get(i))) {
                fail(
                        "volume-date-gap",
                        "Daily volumes must be continuous. Missing dates: "
                                + formatMissingDates(dates)
                                + ".");
            }
        }
    }

    public void validateSlot(List<SlotVolumeRequest> request) {
        if (request == null || request.isEmpty()) {
            return;
        }
        Set<String> seen = new HashSet<>();
        List<SlotVolumeRequest> ordered = new ArrayList<>(request);
        ordered.sort(Comparator.comparing(SlotVolumeRequest::slotStartAt));
        for (int i = 0; i < ordered.size(); i++) {
            SlotVolumeRequest row = ordered.get(i);
            if (row.slotStartAt() == null || row.slotEndAt() == null) {
                fail("volume-slot-required", "Row " + (i + 1) + ": slotStartAt and slotEndAt are required.");
            }
            if (!row.slotEndAt().isAfter(row.slotStartAt())) {
                fail("invalid-slot-bounds", "slotEndAt must be after slotStartAt.");
            }
            long minutes = ChronoUnit.MINUTES.between(row.slotStartAt(), row.slotEndAt());
            if (minutes != SLOT_MINUTES) {
                fail(
                        "volume-slot-duration",
                        "Each slot must be exactly " + SLOT_MINUTES + " minutes.");
            }
            if (row.actualVolume() != null && row.actualVolume().compareTo(BigDecimal.ZERO) < 0) {
                fail("volume-negative", "Row " + (i + 1) + ": actualVolume must be non-negative.");
            }
            String key = row.slotStartAt() + "|" + row.slotEndAt();
            if (!seen.add(key)) {
                fail("volume-slot-duplicate", "Duplicate slot: " + row.slotStartAt() + ".");
            }
        }
        for (int i = 1; i < ordered.size(); i++) {
            SlotVolumeRequest prev = ordered.get(i - 1);
            SlotVolumeRequest next = ordered.get(i);
            if (next.slotStartAt().isBefore(prev.slotEndAt())) {
                fail("volume-slot-overlap", "Slot intervals must not overlap.");
            }
            LocalDate prevDay = prev.slotStartAt().toLocalDate();
            LocalDate nextDay = next.slotStartAt().toLocalDate();
            if (prevDay.equals(nextDay) && !prev.slotEndAt().equals(next.slotStartAt())) {
                fail(
                        "volume-slot-gap",
                        "Slots on " + prevDay
                                + " must be continuous without gaps (missing "
                                + prev.slotEndAt().toLocalTime().truncatedTo(ChronoUnit.MINUTES)
                                + ").");
            }
        }
    }

    /**
     * Validates an imported slot sheet and infers Start date / Weeks.
     * File days must be continuous, each day must be a full 00:00–24:00 grid,
     * and the file must cover a whole number of weeks. Missing slots are rejected.
     * Every file row must have actualVolume >= 0.
     */
    public SlotImportPlan planSlotImport(List<SlotVolumeRequest> request) {
        if (request == null || request.isEmpty()) {
            fail("volume-slot-required", "The file has no slot rows.");
        }
        validateSlot(request);
        requireSlotActualVolumes(request);
        TreeSet<LocalDate> days = new TreeSet<>();
        Map<LocalDateTime, SlotVolumeRequest> byStart = new HashMap<>();
        for (int i = 0; i < request.size(); i++) {
            SlotVolumeRequest row = request.get(i);
            LocalDate day = row.slotStartAt().toLocalDate();
            LocalTime time = row.slotStartAt().toLocalTime();
            if (time.getSecond() != 0 || time.getNano() != 0 || time.getMinute() % 30 != 0) {
                fail(
                        "volume-slot-alignment",
                        "Row " + (i + 1) + ": slot_start must be on the hour or half-hour.");
            }
            int minutes = time.getHour() * 60 + time.getMinute();
            if (minutes < VolumeTrainWindows.SLOT_DAY_START_MINUTES
                    || minutes >= VolumeTrainWindows.SLOT_DAY_END_MINUTES) {
                fail(
                        "volume-slot-window",
                        "Row " + (i + 1) + ": slot_start must be between 00:00 and 23:30.");
            }
            days.add(day);
            byStart.put(row.slotStartAt(), row);
        }
        LocalDate startDate = days.first();
        LocalDate lastDate = days.last();
        LocalDate cursor = startDate;
        LocalDate previous = null;
        while (!cursor.isAfter(lastDate)) {
            if (!days.contains(cursor)) {
                fail(
                        "volume-slot-gap",
                        "Dates must be continuous. Gap between " + previous + " and " + cursor + ".");
            }
            List<VolumeTrainWindows.SlotBound> expected = VolumeTrainWindows.dayBounds(cursor);
            for (VolumeTrainWindows.SlotBound bound : expected) {
                if (!byStart.containsKey(bound.start())) {
                    fail(
                            "volume-slot-gap",
                            "Slots on " + cursor
                                    + " must be continuous without gaps (missing "
                                    + bound.start().toLocalTime().truncatedTo(ChronoUnit.MINUTES)
                                    + ").");
                }
            }
            previous = cursor;
            cursor = cursor.plusDays(1);
        }
        long spanDays = ChronoUnit.DAYS.between(startDate, lastDate) + 1;
        if (spanDays % 7 != 0) {
            fail(
                    "volume-slot-weeks",
                    "Slot Period must be a whole number of weeks. File spans "
                            + spanDays
                            + " days from "
                            + startDate
                            + " to "
                            + lastDate
                            + ".");
        }
        int weeks = (int) (spanDays / 7);
        if (weeks > VolumeTrainWindows.MAX_SLOT_WEEKS) {
            fail(
                    "volume-slot-weeks",
                    "Slot period cannot exceed " + VolumeTrainWindows.MAX_SLOT_WEEKS
                            + " weeks (file spans " + weeks + " weeks from "
                            + startDate + " to " + lastDate + ").");
        }
        List<SlotVolumeRequest> grid = new ArrayList<>();
        for (VolumeTrainWindows.SlotBound bound :
                VolumeTrainWindows.slotTrainBounds(startDate, (short) weeks)) {
            SlotVolumeRequest fileRow = byStart.get(bound.start());
            if (fileRow == null) {
                fail(
                        "volume-slot-gap",
                        "Slots on " + bound.start().toLocalDate()
                                + " must be continuous without gaps (missing "
                                + bound.start().toLocalTime().truncatedTo(ChronoUnit.MINUTES)
                                + ").");
            }
            grid.add(new SlotVolumeRequest(
                    bound.start(),
                    bound.end(),
                    fileRow.actualVolume()));
        }
        return new SlotImportPlan(startDate, (short) weeks, request.size(), grid);
    }

    /**
     * Import / replace rows must match the current Slot Period keys exactly.
     */
    public void validateSlotMatchesPeriod(
            List<SlotVolumeRequest> request, LocalDate slotStartDate, Short slotWeeks) {
        if (slotStartDate == null || slotWeeks == null) {
            fail("slot-period-required", "Set a Slot Period to generate the per-slot grid.");
        }
        validateSlotMatchesPeriod(request, slotStartDate, slotWeeks.shortValue());
    }

    public void validateSlotMatchesPeriod(
            List<SlotVolumeRequest> request, LocalDate slotStartDate, short slotWeeks) {
        List<VolumeTrainWindows.SlotBound> expected =
                VolumeTrainWindows.slotTrainBounds(slotStartDate, slotWeeks);
        if (request == null || request.size() != expected.size()) {
            fail(
                    "volume-slot-period-mismatch",
                    "Slot rows must match the current Slot Period. Download the template and try again.");
        }
        Set<String> expectedKeys = new HashSet<>();
        for (VolumeTrainWindows.SlotBound bound : expected) {
            expectedKeys.add(bound.start() + "|" + bound.end());
        }
        for (SlotVolumeRequest row : request) {
            String key = row.slotStartAt() + "|" + row.slotEndAt();
            if (!expectedKeys.contains(key)) {
                fail(
                        "volume-slot-period-mismatch",
                        "Slot " + row.slotStartAt() + " is outside the current Slot Period.");
            }
        }
    }

    private static void requireNonNegative(BigDecimal value, String field, int index) {
        if (value != null && value.compareTo(BigDecimal.ZERO) < 0) {
            fail("volume-negative", "Row " + (index + 1) + ": " + field + " must be non-negative.");
        }
    }

    private static String formatMissingMonths(Collection<YearMonth> months) {
        List<YearMonth> sorted = new ArrayList<>(new TreeSet<>(months));
        List<String> missing = new ArrayList<>();
        for (int i = 1; i < sorted.size(); i++) {
            YearMonth cursor = sorted.get(i - 1).plusMonths(1);
            while (cursor.isBefore(sorted.get(i))) {
                missing.add(cursor.toString());
                cursor = cursor.plusMonths(1);
            }
        }
        return formatMissingRanges(missing, true);
    }

    private static String formatMissingDates(Collection<LocalDate> dates) {
        List<LocalDate> sorted = new ArrayList<>(new TreeSet<>(dates));
        List<String> missing = new ArrayList<>();
        for (int i = 1; i < sorted.size(); i++) {
            LocalDate cursor = sorted.get(i - 1).plusDays(1);
            while (cursor.isBefore(sorted.get(i))) {
                missing.add(cursor.toString());
                cursor = cursor.plusDays(1);
            }
        }
        return formatMissingRanges(missing, false);
    }

    private static String formatMissingRanges(List<String> missing, boolean months) {
        if (missing.isEmpty()) {
            return "";
        }
        List<String> ranges = new ArrayList<>();
        String start = missing.get(0);
        String prev = start;
        for (int i = 1; i < missing.size(); i++) {
            String key = missing.get(i);
            String next = months
                    ? YearMonth.parse(prev).plusMonths(1).toString()
                    : LocalDate.parse(prev).plusDays(1).toString();
            if (next.equals(key)) {
                prev = key;
                continue;
            }
            ranges.add(start.equals(prev) ? start : start + " – " + prev);
            start = key;
            prev = key;
        }
        ranges.add(start.equals(prev) ? start : start + " – " + prev);
        return String.join(", ", ranges);
    }

    private static void fail(String code, String detail) {
        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, detail);
    }
}
