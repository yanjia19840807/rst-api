package com.cmacgm.gbs.rst.api.common.excel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;

import com.cmacgm.gbs.rst.api.common.error.ApiException;

/**
 * Shared XSSF workbook writer for list / template Excel downloads.
 */
public final class ExcelSheets {

    private ExcelSheets() {
    }

    /**
     * Writes a single-sheet workbook.
     *
     * @param sheetName worksheet name
     * @param headers header cells
     * @param rows body rows; each inner list is one row
     * @return xlsx bytes
     */
    public static byte[] write(String sheetName, List<String> headers, List<List<String>> rows) {
        try (Workbook workbook = new XSSFWorkbook()) {
            writeSheet(workbook, sheetName, headers, rows);
            return bytes(workbook);
        } catch (IOException ex) {
            throw failed(ex);
        }
    }

    /**
     * Appends one worksheet. Callers own the workbook lifecycle.
     *
     * @param workbook open workbook
     * @param sheetName worksheet name
     * @param headers header cells
     * @param rows body rows
     */
    public static void writeSheet(
            Workbook workbook, String sheetName, List<String> headers, List<List<String>> rows) {
        Sheet sheet = workbook.createSheet(sheetName);
        Row header = sheet.createRow(0);
        for (int i = 0; i < headers.size(); i++) {
            header.createCell(i).setCellValue(headers.get(i));
        }
        int rowIdx = 1;
        for (List<String> values : rows) {
            Row row = sheet.createRow(rowIdx++);
            for (int i = 0; i < values.size(); i++) {
                row.createCell(i).setCellValue(values.get(i) == null ? "" : values.get(i));
            }
        }
        sizeColumns(sheet, headers.size(), rows.size());
    }

    /**
     * Serializes an open workbook to xlsx bytes.
     *
     * @param workbook open workbook
     * @return xlsx bytes
     */
    public static byte[] bytes(Workbook workbook) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw failed(ex);
        }
    }

    /**
     * Adds a sheet the importers skip unless its header row has the required columns.
     * Notes stay off the data sheet so they are not read as rows.
     *
     * @param workbook open workbook
     * @param lines one paragraph per row
     */
    public static void writeInstructions(Workbook workbook, List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return;
        }
        Sheet sheet = workbook.createSheet("Instructions");
        for (int i = 0; i < lines.size(); i++) {
            sheet.createRow(i).createCell(0).setCellValue(lines.get(i));
        }
        sheet.setColumnWidth(0, 140 * 256);
    }

    /**
     * Full auto-size walks every cell. Past this many data rows, sample the top
     * of the sheet so a large TMS export does not grow with the row count.
     */
    private static final int AUTO_SIZE_ROW_LIMIT = 100;
    private static final int SAMPLED_COLUMN_CHARS = 48;

    private static void sizeColumns(Sheet sheet, int columns, int dataRows) {
        if (dataRows <= AUTO_SIZE_ROW_LIMIT) {
            for (int i = 0; i < columns; i++) {
                sheet.autoSizeColumn(i);
            }
            return;
        }
        int last = Math.min(sheet.getLastRowNum(), 40);
        for (int i = 0; i < columns; i++) {
            int chars = 8;
            for (int r = 0; r <= last; r++) {
                Row row = sheet.getRow(r);
                if (row == null || row.getCell(i) == null) {
                    continue;
                }
                String text = row.getCell(i).getStringCellValue();
                if (text != null) {
                    chars = Math.max(chars, Math.min(text.length(), SAMPLED_COLUMN_CHARS));
                }
            }
            sheet.setColumnWidth(i, (chars + 2) * 256);
        }
    }

    private static ApiException failed(IOException ex) {
        return new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "excel-export-failed",
                "Unable to export Excel: " + ex.getMessage());
    }
}
