package com.cmacgm.gbs.rst.api.country;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.country.CountryMap.MappingRow;
import com.cmacgm.gbs.rst.api.timesheet.domain.TimesheetSyncErrorCode;

/**
 * Reads Country Mapping. The first row is the header. Columns are
 * {@code CARRIER}, {@code Customer Country}, and {@code Converted Country},
 * matched without regard to case.
 */
public final class CountryMappingWorkbook {

    private static final String CARRIER = "carrier";
    private static final String CUSTOMER_COUNTRY = "customer country";
    private static final String CONVERTED = "converted country";

    private CountryMappingWorkbook() {
    }

    /**
     * @param input workbook bytes
     * @return data rows; blank rows are omitted
     */
    public static List<MappingRow> parse(InputStream input) {
        DataFormatter formatter = new DataFormatter(Locale.ROOT);
        try (Workbook workbook = new XSSFWorkbook(input)) {
            if (workbook.getNumberOfSheets() == 0) {
                throw unavailable("Country Mapping workbook has no sheets.");
            }
            Sheet sheet = workbook.getSheetAt(0);
            Row header = sheet.getRow(0);
            if (header == null) {
                throw unavailable("Country Mapping header row is missing.");
            }
            Map<String, Integer> columns = columns(header, formatter);
            int carrier = required(columns, CARRIER);
            int country = required(columns, CUSTOMER_COUNTRY);
            int converted = required(columns, CONVERTED);
            List<MappingRow> rows = new ArrayList<>();
            for (int index = 1; index <= sheet.getLastRowNum(); index++) {
                Row row = sheet.getRow(index);
                if (row == null) {
                    continue;
                }
                String carrierText = text(row, carrier, formatter);
                String countryText = text(row, country, formatter);
                String convertedText = text(row, converted, formatter);
                if (carrierText.isBlank() && countryText.isBlank() && convertedText.isBlank()) {
                    continue;
                }
                rows.add(new MappingRow(carrierText, countryText, convertedText));
            }
            return List.copyOf(rows);
        } catch (ApiException ex) {
            throw ex;
        } catch (IOException ex) {
            throw unavailable("Country Mapping workbook could not be read.");
        }
    }

    private static Map<String, Integer> columns(Row header, DataFormatter formatter) {
        Map<String, Integer> columns = new LinkedHashMap<>();
        for (Cell cell : header) {
            String name = formatter.formatCellValue(cell).trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
            if (!name.isEmpty()) {
                columns.putIfAbsent(name, cell.getColumnIndex());
            }
        }
        return columns;
    }

    private static int required(Map<String, Integer> columns, String name) {
        Integer index = columns.get(name);
        if (index == null) {
            throw unavailable(
                    "Country Mapping is missing the CARRIER, Customer Country, or Converted Country column.");
        }
        return index;
    }

    private static String text(Row row, int index, DataFormatter formatter) {
        Cell cell = row.getCell(index);
        return cell == null ? "" : formatter.formatCellValue(cell).trim().replaceAll("\\s+", " ");
    }

    private static ApiException unavailable(String message) {
        return new ApiException(HttpStatus.CONFLICT, TimesheetSyncErrorCode.SOURCE_UNAVAILABLE.code(), message);
    }
}
