package com.cmacgm.gbs.rst.api.common.excel;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

/**
 * Reads Excel dates without depending on a Center's display format.
 * A date-formatted cell is read from its serial. Text is accepted only when one calendar date fits.
 */
public final class ExcelDateCells {

    private static final DataFormatter FORMATTER = new DataFormatter(Locale.ROOT);
    private static final Pattern NUMERIC_DATE = Pattern.compile("^(\\d{1,4})([./-])(\\d{1,2})\\2(\\d{1,4})$");
    private static final Pattern TRAILING_TIME = Pattern.compile(
            "^(.*?)[ T](\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*[AaPp][Mm])?)$");
    private static final Pattern YEAR_MONTH = Pattern.compile("^(\\d{4})[./-](\\d{1,2})$");
    private static final Pattern MONTH_YEAR = Pattern.compile("^(\\d{1,2})[./-](\\d{4})$");
    private static final List<DateTimeFormatter> NAMED_DATES = List.of(
            named("d-MMM-uuuu"),
            named("d MMM uuuu"),
            named("MMM d, uuuu"),
            named("MMMM d, uuuu"),
            named("d MMMM uuuu"),
            named("d-MMM-uuuu", Locale.FRENCH),
            named("d MMM uuuu", Locale.FRENCH));
    private static final List<DateTimeFormatter> NAMED_MONTHS = List.of(
            named("MMM-uuuu"),
            named("MMMM-uuuu"),
            named("MMM uuuu"),
            named("MMMM uuuu"),
            named("MMM-uuuu", Locale.FRENCH),
            named("MMMM uuuu", Locale.FRENCH));
    private static final DateTimeFormatter CHINESE_DATE = strict("uuuu年M月d日");
    private static final DateTimeFormatter CHINESE_MONTH = strict("uuuu年M月");

    private ExcelDateCells() {
    }

    /**
     * Calendar date stored in a date-formatted numeric or formula cell.
     *
     * @param cell worksheet cell
     * @return date, or null when the cell is not an Excel date
     */
    public static LocalDate serialDate(Cell cell) {
        if (!isDateSerial(cell)) {
            return null;
        }
        return cell.getLocalDateTimeCellValue().toLocalDate();
    }

    /**
     * Date and time stored in a date-formatted numeric or formula cell.
     *
     * @param cell worksheet cell
     * @return timestamp, or null when the cell is not an Excel date
     */
    public static LocalDateTime serialDateTime(Cell cell) {
        if (!isDateSerial(cell)) {
            return null;
        }
        return cell.getLocalDateTimeCellValue();
    }

    /**
     * Parses display text that is not an Excel date serial.
     * Two-digit years use Excel's 1930–2029 window. A value that is a valid day-month-year
     * and month-day-year is ambiguous and is not guessed.
     *
     * @param raw cell text
     * @return parse result; {@code date} is null unless the text is a single calendar date
     */
    public static DateText parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return DateText.whenBlank();
        }
        String value = raw.trim();
        Matcher timed = TRAILING_TIME.matcher(value);
        if (timed.matches()) {
            value = timed.group(1).trim();
        }
        LocalDate iso = tryDate(value, DateTimeFormatter.ISO_LOCAL_DATE);
        if (iso != null) {
            return DateText.ok(iso);
        }
        LocalDate chinese = tryDate(value, CHINESE_DATE);
        if (chinese != null) {
            return DateText.ok(chinese);
        }
        for (DateTimeFormatter format : NAMED_DATES) {
            LocalDate named = tryDate(value, format);
            if (named != null) {
                return DateText.ok(named);
            }
        }
        return numericDate(value);
    }

    /**
     * Parses a month from text. A full date uses that date's month.
     *
     * @param raw cell text
     * @return parse result; {@code month} is null unless one month fits
     */
    public static MonthText parseMonth(String raw) {
        if (raw == null || raw.isBlank()) {
            return MonthText.whenBlank();
        }
        String value = raw.trim();
        try {
            return MonthText.ok(YearMonth.parse(value));
        } catch (DateTimeParseException ignored) {
            // try other center formats
        }
        Matcher yearMonth = YEAR_MONTH.matcher(value);
        if (yearMonth.matches()) {
            YearMonth parsed = yearMonth(Integer.parseInt(yearMonth.group(1)), Integer.parseInt(yearMonth.group(2)));
            return parsed == null ? MonthText.unrecognized() : MonthText.ok(parsed);
        }
        Matcher monthYear = MONTH_YEAR.matcher(value);
        if (monthYear.matches()) {
            YearMonth parsed = yearMonth(Integer.parseInt(monthYear.group(2)), Integer.parseInt(monthYear.group(1)));
            return parsed == null ? MonthText.unrecognized() : MonthText.ok(parsed);
        }
        YearMonth chinese = tryMonth(value, CHINESE_MONTH);
        if (chinese != null) {
            return MonthText.ok(chinese);
        }
        for (DateTimeFormatter format : NAMED_MONTHS) {
            YearMonth named = tryMonth(value, format);
            if (named != null) {
                return MonthText.ok(named);
            }
        }
        DateText date = parseDate(value);
        if (date.ambiguous()) {
            return MonthText.whenAmbiguous();
        }
        if (date.date() != null) {
            return MonthText.ok(YearMonth.from(date.date()));
        }
        return MonthText.unrecognized();
    }

    /**
     * Parses a date plus a clock time. The date follows {@link #parseDate(String)}.
     *
     * @param raw cell text
     * @return timestamp, or null dateTime when the text does not contain one
     */
    public static DateTimeText parseDateTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return DateTimeText.whenBlank();
        }
        String value = raw.trim();
        if (value.endsWith("Z") || value.endsWith("z")) {
            value = value.substring(0, value.length() - 1).trim();
        }
        Matcher timed = TRAILING_TIME.matcher(value);
        if (!timed.matches()) {
            return DateTimeText.unrecognized();
        }
        DateText date = parseDate(timed.group(1));
        if (date.ambiguous()) {
            return DateTimeText.whenAmbiguous();
        }
        if (date.date() == null) {
            return DateTimeText.unrecognized();
        }
        LocalTime time = parseTime(timed.group(2));
        if (time == null) {
            return DateTimeText.unrecognized();
        }
        return DateTimeText.ok(LocalDateTime.of(date.date(), time));
    }

    /**
     * First sheet whose header row contains every required name.
     * An Instructions sheet is used only when it actually has those headers.
     *
     * @param workbook workbook with at least one sheet
     * @param formatter cell formatter
     * @param normalize header normalizer
     * @param required required header names after normalization
     * @return matching sheet, or the first data sheet when none match
     */
    public static Sheet findSheet(
            Workbook workbook,
            DataFormatter formatter,
            UnaryOperator<String> normalize,
            List<String> required) {
        Sheet fallback = null;
        for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
            Sheet sheet = workbook.getSheetAt(i);
            if (fallback == null && !"instructions".equalsIgnoreCase(sheet.getSheetName())) {
                fallback = sheet;
            }
            Row header = sheet.getRow(0);
            if (header == null) {
                continue;
            }
            java.util.Set<String> names = new java.util.HashSet<>();
            for (Cell cell : header) {
                String value = normalize.apply(formatter.formatCellValue(cell));
                if (value != null && !value.isBlank()) {
                    names.add(value);
                }
            }
            if (names.containsAll(required)) {
                return sheet;
            }
        }
        return fallback != null ? fallback : workbook.getSheetAt(0);
    }

    /**
     * Visible text of a cell, for error messages.
     *
     * @param cell worksheet cell, may be null
     * @return trimmed text, or empty
     */
    public static String text(Cell cell) {
        if (cell == null) {
            return "";
        }
        return FORMATTER.formatCellValue(cell).trim();
    }

    private static boolean isDateSerial(Cell cell) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return false;
        }
        CellType type = cell.getCellType();
        if (type == CellType.FORMULA) {
            type = cell.getCachedFormulaResultType();
        }
        if (type != CellType.NUMERIC) {
            return false;
        }
        try {
            return DateUtil.isCellDateFormatted(cell);
        } catch (IllegalStateException ex) {
            return false;
        }
    }

    private static DateText numericDate(String value) {
        Matcher matcher = NUMERIC_DATE.matcher(value);
        if (!matcher.matches()) {
            return DateText.unrecognized();
        }
        int first = Integer.parseInt(matcher.group(1));
        int middle = Integer.parseInt(matcher.group(3));
        int last = Integer.parseInt(matcher.group(4));
        if (matcher.group(1).length() == 4) {
            LocalDate date = date(first, middle, last);
            return date == null ? DateText.unrecognized() : DateText.ok(date);
        }
        if (matcher.group(4).length() != 4 && matcher.group(4).length() != 2) {
            return DateText.unrecognized();
        }
        int year = expandYear(last);
        LocalDate dayMonth = date(year, middle, first);
        LocalDate monthDay = date(year, first, middle);
        LocalDate yearFirst = null;
        if (matcher.group(1).length() <= 2 && matcher.group(4).length() == 2) {
            yearFirst = date(expandYear(first), middle, last);
        }
        java.util.Set<LocalDate> found = new java.util.LinkedHashSet<>();
        if (dayMonth != null) {
            found.add(dayMonth);
        }
        if (monthDay != null) {
            found.add(monthDay);
        }
        if (yearFirst != null) {
            found.add(yearFirst);
        }
        if (found.size() == 1) {
            return DateText.ok(found.iterator().next());
        }
        if (found.size() > 1) {
            return DateText.whenAmbiguous();
        }
        return DateText.unrecognized();
    }

    private static int expandYear(int year) {
        if (year >= 100) {
            return year;
        }
        return year >= 30 ? 1900 + year : 2000 + year;
    }

    private static LocalDate date(int year, int month, int day) {
        try {
            return LocalDate.of(year, month, day);
        } catch (DateTimeException ex) {
            return null;
        }
    }

    private static YearMonth yearMonth(int year, int month) {
        try {
            return YearMonth.of(year, month);
        } catch (DateTimeException ex) {
            return null;
        }
    }

    private static LocalDate tryDate(String value, DateTimeFormatter format) {
        try {
            return LocalDate.parse(value, format);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static YearMonth tryMonth(String value, DateTimeFormatter format) {
        try {
            return YearMonth.parse(value, format);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static LocalTime parseTime(String raw) {
        String value = raw.trim().replaceAll("(?i)([0-9])([ap]m)$", "$1 $2").toUpperCase(Locale.ROOT);
        DateTimeFormatter[] formats = {
                DateTimeFormatter.ofPattern("H:mm[:ss]"),
                DateTimeFormatter.ofPattern("h:mm[:ss] a", Locale.ENGLISH)
        };
        for (DateTimeFormatter format : formats) {
            try {
                return LocalTime.parse(value, format);
            } catch (DateTimeParseException ignored) {
                // try next
            }
        }
        return null;
    }

    private static DateTimeFormatter named(String pattern) {
        return named(pattern, Locale.ENGLISH);
    }

    private static DateTimeFormatter named(String pattern, Locale locale) {
        return new DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern(pattern)
                .toFormatter(locale)
                .withResolverStyle(ResolverStyle.STRICT);
    }

    private static DateTimeFormatter strict(String pattern) {
        return new DateTimeFormatterBuilder()
                .appendPattern(pattern)
                .parseDefaulting(ChronoField.DAY_OF_MONTH, 1)
                .toFormatter(Locale.ROOT)
                .withResolverStyle(ResolverStyle.STRICT);
    }

    /**
     * Text date parse result.
     *
     * @param date parsed date, or null
     * @param ambiguous true when more than one Center could read the text
     * @param blank true when the cell text is empty
     */
    public record DateText(LocalDate date, boolean ambiguous, boolean blank) {
        static DateText ok(LocalDate date) {
            return new DateText(date, false, false);
        }

        static DateText whenAmbiguous() {
            return new DateText(null, true, false);
        }

        static DateText unrecognized() {
            return new DateText(null, false, false);
        }

        static DateText whenBlank() {
            return new DateText(null, false, true);
        }
    }

    /**
     * Text month parse result.
     *
     * @param month parsed month, or null
     * @param ambiguous true when the text is an ambiguous full date
     * @param blank true when the cell text is empty
     */
    public record MonthText(YearMonth month, boolean ambiguous, boolean blank) {
        static MonthText ok(YearMonth month) {
            return new MonthText(month, false, false);
        }

        static MonthText whenAmbiguous() {
            return new MonthText(null, true, false);
        }

        static MonthText unrecognized() {
            return new MonthText(null, false, false);
        }

        static MonthText whenBlank() {
            return new MonthText(null, false, true);
        }
    }

    /**
     * Text date-time parse result.
     *
     * @param dateTime parsed timestamp, or null
     * @param ambiguous true when the date part fits more than one Center
     * @param blank true when the cell text is empty
     */
    public record DateTimeText(LocalDateTime dateTime, boolean ambiguous, boolean blank) {
        static DateTimeText ok(LocalDateTime dateTime) {
            return new DateTimeText(dateTime, false, false);
        }

        static DateTimeText whenAmbiguous() {
            return new DateTimeText(null, true, false);
        }

        static DateTimeText unrecognized() {
            return new DateTimeText(null, false, false);
        }

        static DateTimeText whenBlank() {
            return new DateTimeText(null, false, true);
        }
    }
}
