package com.cmacgm.gbs.rst.api.exercise.associateddata.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.DailyVolumeRequest;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.MonthlyVolumeRequest;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.SlotVolumeRequest;

class VolumeExcelServiceTests {

    private final VolumeExcelService excel = new VolumeExcelService();

    @Test
    void slotRoundTripKeepsCivilWallClock() {
        LocalDateTime start = LocalDateTime.of(2026, 3, 15, 8, 0);
        List<SlotVolumeRequest> rows = List.of(
                new SlotVolumeRequest(start, start.plusMinutes(30), BigDecimal.TEN));
        byte[] bytes = excel.exportSlot(rows);
        List<SlotVolumeRequest> parsed = excel.parseSlot(new ByteArrayInputStream(bytes));
        assertThat(parsed).hasSize(1);
        assertThat(parsed.getFirst().slotStartAt()).isEqualTo(start);
        assertThat(parsed.getFirst().slotEndAt()).isEqualTo(start.plusMinutes(30));
    }

    @Test
    void slotTextCellKeepsCivilWallClock() throws Exception {
        try (Workbook workbook = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet();
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("slot_start");
            header.createCell(1).setCellValue("actual_volume");
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue("2026-03-15 08:00");
            row.createCell(1).setCellValue(10);
            workbook.write(out);
            List<SlotVolumeRequest> parsed = excel.parseSlot(new ByteArrayInputStream(out.toByteArray()));
            assertThat(parsed).hasSize(1);
            assertThat(parsed.getFirst().slotStartAt()).isEqualTo(LocalDateTime.of(2026, 3, 15, 8, 0));
            assertThat(parsed.getFirst().slotEndAt()).isEqualTo(LocalDateTime.of(2026, 3, 15, 8, 30));
        }
    }

    @Test
    void dailyDateCellsKeepTheStoredDateForCenterDisplays() throws Exception {
        LocalDate expected = LocalDate.of(2026, 12, 17);
        for (String format : List.of("dd-mm-yyyy", "mm/dd/yyyy", "dd/mm/yyyy", "dd.mm.yyyy", "yyyy/mm/dd", "m/d/yy")) {
            List<DailyVolumeRequest> parsed = excel.parseDaily(new ByteArrayInputStream(dailyDateCell(format)));
            assertThat(parsed).hasSize(1);
            assertThat(parsed.getFirst().volumeDate()).isEqualTo(expected);
        }
    }

    @Test
    void dailyTextAcceptsUnambiguousCenterDatesAndReportsTheOriginalText() throws Exception {
        assertThat(excel.parseDaily(new ByteArrayInputStream(dailyText("2026-12-17"))).getFirst().volumeDate())
                .isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(excel.parseDaily(new ByteArrayInputStream(dailyText("17-12-2026"))).getFirst().volumeDate())
                .isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(excel.parseDaily(new ByteArrayInputStream(dailyText("12/17/2026"))).getFirst().volumeDate())
                .isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(excel.parseDaily(new ByteArrayInputStream(dailyText("17.12.2026"))).getFirst().volumeDate())
                .isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(excel.parseDaily(new ByteArrayInputStream(dailyText("17-Dec-2026"))).getFirst().volumeDate())
                .isEqualTo(LocalDate.of(2026, 12, 17));

        assertThatThrownBy(() -> excel.parseDaily(new ByteArrayInputStream(dailyText("03/04/2026"))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("03/04/2026")
                .hasMessageContaining("ambiguous");
        assertThatThrownBy(() -> excel.parseDaily(new ByteArrayInputStream(dailyText("not-a-date"))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("not-a-date");
    }

    @Test
    void instructionsSheetIsNotImported() throws Exception {
        assertThat(excel.parseDaily(new ByteArrayInputStream(excel.exportDailyBlank()))).isEmpty();

        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet notes = workbook.createSheet("Instructions");
            notes.createRow(0).createCell(0).setCellValue("This sheet is ignored on import. date 17-12-2026");
            Sheet daily = workbook.createSheet("Daily");
            Row header = daily.createRow(0);
            header.createCell(0).setCellValue("date");
            header.createCell(1).setCellValue("actual_volume");
            Row row = daily.createRow(1);
            row.createCell(0).setCellValue("2026-12-17");
            row.createCell(1).setCellValue(10);
            workbook.write(out);
            List<DailyVolumeRequest> parsed = excel.parseDaily(new ByteArrayInputStream(out.toByteArray()));
            assertThat(parsed).hasSize(1);
            assertThat(parsed.getFirst().volumeDate()).isEqualTo(LocalDate.of(2026, 12, 17));
        }
    }

    @Test
    void monthlyDateCellUsesTheStoredMonth() throws Exception {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Monthly");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("month");
            header.createCell(1).setCellValue("actual_volume");
            Row row = sheet.createRow(1);
            Cell month = row.createCell(0);
            month.setCellValue(LocalDate.of(2026, 12, 1));
            CellStyle style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat("mmm-yyyy"));
            month.setCellStyle(style);
            row.createCell(1).setCellValue(10);
            workbook.write(out);
            List<MonthlyVolumeRequest> parsed = excel.parseMonthly(new ByteArrayInputStream(out.toByteArray()));
            assertThat(parsed).hasSize(1);
            assertThat(parsed.getFirst().month()).isEqualTo("2026-12");
        }
    }

    @Test
    void slotTextAcceptsDayMonthYear() throws Exception {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet();
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("slot_start");
            header.createCell(1).setCellValue("actual_volume");
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue("17-12-2026 08:00");
            row.createCell(1).setCellValue(10);
            workbook.write(out);
            List<SlotVolumeRequest> parsed = excel.parseSlot(new ByteArrayInputStream(out.toByteArray()));
            assertThat(parsed.getFirst().slotStartAt()).isEqualTo(LocalDateTime.of(2026, 12, 17, 8, 0));
        }
    }

    private byte[] dailyDateCell(String format) throws Exception {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Daily");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("date");
            header.createCell(1).setCellValue("actual_volume");
            Row row = sheet.createRow(1);
            Cell date = row.createCell(0);
            date.setCellValue(LocalDate.of(2026, 12, 17));
            CellStyle style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat(format));
            date.setCellStyle(style);
            row.createCell(1).setCellValue(10);
            workbook.write(out);
            return out.toByteArray();
        }
    }

    private byte[] dailyText(String value) throws Exception {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Daily");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("date");
            header.createCell(1).setCellValue("actual_volume");
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue(value);
            row.createCell(1).setCellValue(10);
            workbook.write(out);
            return out.toByteArray();
        }
    }
}
