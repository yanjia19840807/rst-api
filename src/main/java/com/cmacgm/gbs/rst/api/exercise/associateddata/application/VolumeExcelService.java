package com.cmacgm.gbs.rst.api.exercise.associateddata.application;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.cmacgm.gbs.rst.api.common.excel.ExcelDateCells;
import com.cmacgm.gbs.rst.api.common.excel.ExcelDateCells.DateText;
import com.cmacgm.gbs.rst.api.common.excel.ExcelDateCells.DateTimeText;
import com.cmacgm.gbs.rst.api.common.excel.ExcelDateCells.MonthText;
import com.cmacgm.gbs.rst.api.common.excel.ExcelSheets;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.DailyVolumeRequest;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.MonthlyVolumeRequest;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.SlotVolumeRequest;
import com.cmacgm.gbs.rst.api.common.error.ApiException;

/**
 * Excel import/export for Exercise volume input (monthly / daily / per-slot).
 */
@Component
public class VolumeExcelService {

    private static final List<String> MONTHLY_HEADERS = List.of("month", "actual_volume", "commercial_ratio");
    private static final List<String> DAILY_HEADERS = List.of("date", "actual_volume", "daily_adjustment_ratio");
    private static final List<String> MONTHLY_REQUIRED = List.of("month", "actual_volume");
    private static final List<String> DAILY_REQUIRED = List.of("date", "actual_volume");
    private static final List<String> SLOT_HEADERS = List.of("slot_start", "actual_volume");
    private static final long SLOT_MINUTES = 30;
    private static final String SLOT_EXCEL_DATE_FORMAT = "yyyy-mm-dd hh:mm";
    private static final List<String> MONTHLY_INSTRUCTIONS = List.of(
            "This sheet is ignored on import. Keep rows on the Monthly sheet, under the header. Do not paste these notes onto the data sheet.",
            "",
            "month",
            "Each Center may display dates differently, for example Dec-2026, 12/2026, 2026/12, or 17-12-2026.",
            "A real Excel date is accepted in any of those displays. Import stores the month Excel saved.",
            "You can also type text as YYYY-MM, for example 2026-12. Month names such as Dec-2026 are accepted.",
            "Text such as 03/04/2026 is ambiguous across Centers and is rejected. The error shows the text that was read.",
            "Months must be continuous, overlap or adjoin existing Toolkit months, and be on or before the Sizing Month.",
            "",
            "actual_volume",
            "Required on every row. Use a number, zero or greater.",
            "",
            "commercial_ratio",
            "Optional. Use a number, or leave the cell blank.");
    private static final List<String> DAILY_INSTRUCTIONS = List.of(
            "This sheet is ignored on import. Keep rows on the Daily sheet, under the header. Do not paste these notes onto the data sheet.",
            "",
            "date",
            "Each Center may display the same date differently, for example 17-12-2026, 12/17/2026, 17.12.2026, or 2026/12/17.",
            "A real Excel date is accepted in any of those displays. Import reads the date Excel stored, not the display text.",
            "You can also type the date as text in YYYY-MM-DD, for example 2026-12-17.",
            "Text such as 03/04/2026 is ambiguous across Centers and is rejected. The error shows the text that was read.",
            "Dates must be continuous, overlap or adjoin existing Toolkit dates, and be on or before the last day of the Sizing Month.",
            "",
            "actual_volume",
            "Required on every row. Use a number, zero or greater.",
            "",
            "daily_adjustment_ratio",
            "Optional. Use a number, or leave the cell blank.");
    private static final List<String> SLOT_INSTRUCTIONS = List.of(
            "This sheet is ignored on import. Keep rows on the Per-slot sheet, under the header. Do not paste these notes onto the data sheet.",
            "",
            "slot_start",
            "Enter a real Excel date and time. Any Center display is accepted, for example 17-12-2026 08:00 or 12/17/2026 8:00 AM.",
            "Or type text as YYYY-MM-DD HH:mm, for example 2026-12-17 08:00.",
            "Text such as 03/04/2026 08:00 is ambiguous across Centers and is rejected. The error shows the text that was read.",
            "Each value is the start of a 30-minute slot from 00:00 through 23:30.",
            "Dates must be continuous. Each day must include every 30-minute slot. The file must cover a whole number of weeks from 1 to 12.",
            "",
            "actual_volume",
            "Required on every row. Use a number, zero or greater.");
    private static final List<DateTimeFormatter> SLOT_START_TEXT_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE_TIME,
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm[:ss]"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm[:ss]"),
            DateTimeFormatter.ofPattern("yyyy/M/d H:mm[:ss]"),
            new DateTimeFormatterBuilder()
                    .appendPattern("dd-MMM-yyyy[ HH:mm[:ss]]")
                    .parseDefaulting(ChronoField.HOUR_OF_DAY, 0)
                    .parseDefaulting(ChronoField.MINUTE_OF_HOUR, 0)
                    .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
                    .toFormatter(Locale.ENGLISH));

    private final DataFormatter formatter = new DataFormatter(Locale.ROOT);

    public byte[] exportMonthlyBlank() {
        return writeSheet("Monthly", MONTHLY_HEADERS, List.of(), MONTHLY_INSTRUCTIONS);
    }

    public byte[] exportDailyBlank() {
        return writeSheet("Daily", DAILY_HEADERS, List.of(), DAILY_INSTRUCTIONS);
    }

    public byte[] exportSlotBlank() {
        return writeSheet("Per-slot", SLOT_HEADERS, List.of(), SLOT_INSTRUCTIONS);
    }

    public byte[] exportMonthly(List<MonthlyVolumeRequest> rows) {
        List<List<String>> body = new ArrayList<>();
        for (MonthlyVolumeRequest row : rows) {
            body.add(List.of(
                    row.month(),
                    row.actualVolume() == null ? "" : row.actualVolume().toPlainString(),
                    row.commercialRatio() == null ? "" : row.commercialRatio().toPlainString()));
        }
        return writeSheet("Monthly", MONTHLY_HEADERS, body, MONTHLY_INSTRUCTIONS);
    }

    public byte[] exportDaily(List<DailyVolumeRequest> rows) {
        List<List<String>> body = new ArrayList<>();
        for (DailyVolumeRequest row : rows) {
            body.add(List.of(
                    row.volumeDate().toString(),
                    row.actualVolume() == null ? "" : row.actualVolume().toPlainString(),
                    row.dailyAdjustmentRatio() == null
                            ? ""
                            : row.dailyAdjustmentRatio().toPlainString()));
        }
        return writeSheet("Daily", DAILY_HEADERS, body, DAILY_INSTRUCTIONS);
    }

    public byte[] exportSlot(List<SlotVolumeRequest> rows) {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Per-slot");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("slot_start");
            header.createCell(1).setCellValue("actual_volume");
            CellStyle dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.createDataFormat().getFormat(SLOT_EXCEL_DATE_FORMAT));
            int rowIdx = 1;
            for (SlotVolumeRequest row : rows) {
                Row excelRow = sheet.createRow(rowIdx++);
                Cell startCell = excelRow.createCell(0);
                startCell.setCellValue(row.slotStartAt());
                startCell.setCellStyle(dateStyle);
                if (row.actualVolume() != null) {
                    excelRow.createCell(1).setCellValue(row.actualVolume().doubleValue());
                } else {
                    excelRow.createCell(1).setBlank();
                }
            }
            sheet.autoSizeColumn(0);
            sheet.autoSizeColumn(1);
            ExcelSheets.writeInstructions(workbook, SLOT_INSTRUCTIONS);
            workbook.setActiveSheet(0);
            workbook.setSelectedTab(0);
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw conflict("excel-export-failed", "Unable to export volume Excel: " + ex.getMessage());
        }
    }

    public List<MonthlyVolumeRequest> parseMonthly(InputStream inputStream) {
        try (Workbook workbook = new XSSFWorkbook(inputStream)) {
            Sheet sheet = openSheet(workbook, MONTHLY_REQUIRED);
            Map<String, Integer> headers = readHeaders(sheet.getRow(0), MONTHLY_REQUIRED);
            List<MonthlyVolumeRequest> out = new ArrayList<>();
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row excelRow = sheet.getRow(i);
                if (excelRow == null || isBlank(excelRow, headers)) {
                    continue;
                }
                YearMonth month = readMonth(excelRow.getCell(headers.get("month")), i);
                out.add(new MonthlyVolumeRequest(
                        month.toString(),
                        parseDecimal(cell(excelRow, headers.get("actual_volume")), i - 1, "actual_volume"),
                        parseDecimal(cell(excelRow, headers.get("commercial_ratio")), i - 1, "commercial_ratio")));
            }
            return out;
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException ex) {
            throw conflict("invalid-excel", "Unable to read volume Excel: " + ex.getMessage());
        }
    }

    public List<DailyVolumeRequest> parseDaily(InputStream inputStream) {
        try (Workbook workbook = new XSSFWorkbook(inputStream)) {
            Sheet sheet = openSheet(workbook, DAILY_REQUIRED);
            Map<String, Integer> headers = readHeaders(sheet.getRow(0), DAILY_REQUIRED);
            List<DailyVolumeRequest> out = new ArrayList<>();
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row excelRow = sheet.getRow(i);
                if (excelRow == null || isBlank(excelRow, headers)) {
                    continue;
                }
                LocalDate date = readDailyDate(excelRow.getCell(headers.get("date")), i);
                out.add(new DailyVolumeRequest(
                        date,
                        parseDecimal(cell(excelRow, headers.get("actual_volume")), i - 1, "actual_volume"),
                        parseDecimal(cell(excelRow, headers.get("daily_adjustment_ratio")), i - 1, "daily_adjustment_ratio")));
            }
            return out;
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException ex) {
            throw conflict("invalid-excel", "Unable to read volume Excel: " + ex.getMessage());
        }
    }

    public List<SlotVolumeRequest> parseSlot(InputStream inputStream) {
        try (Workbook workbook = new XSSFWorkbook(inputStream)) {
            if (workbook.getNumberOfSheets() == 0) {
                throw conflict("invalid-excel", "Workbook has no sheets.");
            }
            Sheet sheet = openSheet(workbook, SLOT_HEADERS);
            Map<String, Integer> headers = readHeaders(sheet.getRow(0), SLOT_HEADERS);
            List<SlotVolumeRequest> out = new ArrayList<>();
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row excelRow = sheet.getRow(i);
                if (excelRow == null || isBlank(excelRow, headers)) {
                    continue;
                }
                LocalDateTime startAt = readSlotStart(excelRow.getCell(headers.get("slot_start")), i);
                LocalDateTime endAt = startAt.plusMinutes(SLOT_MINUTES);
                BigDecimal volume = parseDecimal(
                        cell(excelRow, headers.get("actual_volume")), i - 1, "actual_volume");
                out.add(new SlotVolumeRequest(startAt, endAt, volume));
            }
            return out;
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException ex) {
            throw conflict("invalid-excel", "Unable to read volume Excel: " + ex.getMessage());
        }
    }

    private Sheet openSheet(Workbook workbook, List<String> requiredHeaders) {
        if (workbook.getNumberOfSheets() == 0) {
            throw conflict("invalid-excel", "Workbook has no sheets.");
        }
        return ExcelDateCells.findSheet(
                workbook,
                formatter,
                value -> value == null ? "" : value.trim().toLowerCase(Locale.ROOT),
                requiredHeaders);
    }

    private byte[] writeSheet(
            String sheetName,
            List<String> headers,
            List<List<String>> rows,
            List<String> instructions) {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet(sheetName);
            Row header = sheet.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                header.createCell(i).setCellValue(headers.get(i));
            }
            int rowIdx = 1;
            for (List<String> values : rows) {
                Row row = sheet.createRow(rowIdx++);
                for (int i = 0; i < values.size(); i++) {
                    row.createCell(i).setCellValue(values.get(i));
                }
            }
            for (int i = 0; i < headers.size(); i++) {
                sheet.autoSizeColumn(i);
            }
            ExcelSheets.writeInstructions(workbook, instructions);
            workbook.setActiveSheet(0);
            workbook.setSelectedTab(0);
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw conflict("excel-export-failed", "Unable to export volume Excel: " + ex.getMessage());
        }
    }

    private Map<String, Integer> readHeaders(Row headerRow, List<String> required) {
        if (headerRow == null) {
            throw conflict("invalid-excel", "Missing header row.");
        }
        Map<String, Integer> headers = new HashMap<>();
        for (Cell cell : headerRow) {
            String value = formatter.formatCellValue(cell).trim().toLowerCase(Locale.ROOT);
            if (!value.isBlank()) {
                headers.put(value, cell.getColumnIndex());
            }
        }
        for (String name : required) {
            if (!headers.containsKey(name)) {
                throw conflict("invalid-excel", "Missing required column: " + name + ".");
            }
        }
        return headers;
    }

    private boolean isBlank(Row row, Map<String, Integer> headers) {
        for (Integer index : headers.values()) {
            if (!cell(row, index).isBlank()) {
                return false;
            }
        }
        return true;
    }

    private String cell(Row row, Integer index) {
        if (index == null) {
            return "";
        }
        return formatter.formatCellValue(row.getCell(index)).trim();
    }

    private YearMonth readMonth(Cell cell, int sheetRowIndex) {
        int displayRow = sheetRowIndex + 1;
        LocalDate serial = ExcelDateCells.serialDate(cell);
        String raw = ExcelDateCells.text(cell);
        if (serial != null) {
            return YearMonth.from(serial);
        }
        MonthText parsed = ExcelDateCells.parseMonth(raw);
        if (parsed.month() != null) {
            return parsed.month();
        }
        if (parsed.blank()) {
            throw conflict("invalid-excel", "Row " + displayRow + ": month is required (Excel date or YYYY-MM).");
        }
        if (parsed.ambiguous()) {
            throw conflict(
                    "invalid-excel",
                    "Row " + displayRow + ": month \"" + show(raw)
                            + "\" is ambiguous across Centers. Use an Excel date or YYYY-MM.");
        }
        throw conflict(
                "invalid-excel",
                "Row " + displayRow + ": month must be an Excel date or YYYY-MM (got \"" + show(raw) + "\").");
    }

    private LocalDate readDailyDate(Cell cell, int sheetRowIndex) {
        int displayRow = sheetRowIndex + 1;
        LocalDate serial = ExcelDateCells.serialDate(cell);
        String raw = ExcelDateCells.text(cell);
        if (serial != null) {
            return serial;
        }
        DateText parsed = ExcelDateCells.parseDate(raw);
        if (parsed.date() != null) {
            return parsed.date();
        }
        if (parsed.blank()) {
            throw conflict("invalid-excel", "Row " + displayRow + ": date is required (Excel date or YYYY-MM-DD).");
        }
        if (parsed.ambiguous()) {
            throw conflict(
                    "invalid-excel",
                    "Row " + displayRow + ": date \"" + show(raw)
                            + "\" is ambiguous across Centers. Use an Excel date or YYYY-MM-DD.");
        }
        throw conflict(
                "invalid-excel",
                "Row " + displayRow + ": date must be an Excel date or YYYY-MM-DD (got \"" + show(raw) + "\").");
    }

    private LocalDateTime readSlotStart(Cell cell, int sheetRowIndex) {
        int displayRow = sheetRowIndex + 1;
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            throw conflict("invalid-excel", "Row " + displayRow + ": slot_start is required.");
        }
        if (cell.getCellType() == CellType.NUMERIC
                && (DateUtil.isCellDateFormatted(cell)
                        || DateUtil.isValidExcelDate(cell.getNumericCellValue()))) {
            return cell.getLocalDateTimeCellValue();
        }
        if (cell.getCellType() == CellType.FORMULA
                && cell.getCachedFormulaResultType() == CellType.NUMERIC
                && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue();
        }
        String raw = formatter.formatCellValue(cell).trim();
        if (raw.isBlank()) {
            throw conflict("invalid-excel", "Row " + displayRow + ": slot_start is required.");
        }
        LocalDateTime parsed = parseSlotStartText(raw);
        if (parsed != null) {
            return parsed;
        }
        DateTimeText flexible = ExcelDateCells.parseDateTime(raw);
        if (flexible.dateTime() != null) {
            return flexible.dateTime();
        }
        if (flexible.ambiguous()) {
            throw conflict(
                    "invalid-excel",
                    "Row " + displayRow + ": slot_start \"" + show(raw)
                            + "\" is ambiguous across Centers. Use an Excel date/time or YYYY-MM-DD HH:mm.");
        }
        throw conflict(
                "invalid-excel",
                "Row " + displayRow + ": slot_start must be an Excel date/time or YYYY-MM-DD HH:mm (got \""
                        + show(raw) + "\").");
    }

    private static LocalDateTime parseSlotStartText(String raw) {
        String value = raw.trim();
        if (value.endsWith("Z") || value.endsWith("z")) {
            value = value.substring(0, value.length() - 1);
        }
        String normalized = value.contains("T") ? value : value.replace(' ', 'T');
        try {
            return LocalDateTime.parse(normalized);
        } catch (DateTimeParseException ignored) {
            // fall through
        }
        for (DateTimeFormatter format : SLOT_START_TEXT_FORMATS) {
            try {
                return LocalDateTime.parse(value, format);
            } catch (DateTimeParseException ignored) {
                // try next
            }
        }
        return null;
    }

    private BigDecimal parseDecimal(String raw, int index, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw.trim().replace(",", ""));
        } catch (NumberFormatException ex) {
            throw conflict(
                    "invalid-excel",
                    "Row " + (index + 2) + ": " + field + " must be numeric (got \"" + show(raw) + "\").");
        }
    }

    private static String show(String raw) {
        return raw == null ? "" : raw.trim().replace("\"", "'");
    }

    private static ApiException conflict(String code, String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, detail);
    }
}
