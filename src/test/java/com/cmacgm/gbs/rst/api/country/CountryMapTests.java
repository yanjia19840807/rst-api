package com.cmacgm.gbs.rst.api.country;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Set;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.cmacgm.gbs.rst.api.country.CountryMap.MappingRow;

class CountryMapTests {

    @Test
    void mapsCarrierAndCountryOntoTheActiveTitle() {
        CountryMap map = CountryMap.of(
                Set.of("CHINA", "SOUTH KOREA"),
                List.of(
                        new MappingRow("CEVA", "BOLLORE CHINA 1", "china"),
                        new MappingRow("ceva", "BOLLORE CHINA 6", "CHINA"),
                        new MappingRow("CEVA", "BOLLORE SOUTH KOREA", "SOUTH KOREA")));

        assertThat(map.convert("Ceva", "BOLLORE CHINA 1").country()).isEqualTo("CHINA");
        assertThat(map.convert("CEVA", "bollore south korea").country()).isEqualTo("SOUTH KOREA");
    }

    @Test
    void rejectsAMissingPairAConflictAndANameOutsideTheStandard() {
        CountryMap map = CountryMap.of(
                Set.of("CHINA"),
                List.of(
                        new MappingRow("CEVA", "BOLLORE CHINA 1", "CHINA"),
                        new MappingRow("CEVA", "BOLLORE CHINA 1", "MALAYSIA"),
                        new MappingRow("ANL", "FRANCE", "EUROPE")));

        assertThat(map.convert("CMA CGM", "china").country()).isEqualTo("CHINA");
        assertThat(map.convert("CEVA", "BOLLORE CHINA 1").message()).contains("more than one");
        assertThat(map.convert("ANL", "FRANCE").message()).contains("not an active REF Customer Country");
        assertThat(map.convert("CEVA", "MALAYSIA 1").message()).contains("is not in Country Mapping");
    }

    @Test
    void mappingPairOverridesANameAlreadyOnTheReferenceList() {
        CountryMap map = CountryMap.of(
                Set.of("CHINA", "HONG KONG SAR, CHINA"),
                List.of(new MappingRow("CEVA", "CHINA", "HONG KONG SAR, CHINA")));

        assertThat(map.convert("CEVA", "CHINA").country()).isEqualTo("HONG KONG SAR, CHINA");
        assertThat(map.convert("CMA CGM", "CHINA").country()).isEqualTo("CHINA");
    }

    @Test
    void readsTheThreeNamedColumns() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet();
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("CARRIER");
            header.createCell(1).setCellValue("Customer Country");
            header.createCell(2).setCellValue("Converted Country");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("CEVA");
            row.createCell(1).setCellValue("BOLLORE CHINA 1");
            row.createCell(2).setCellValue("CHINA");
            workbook.write(out);
        }

        assertThat(CountryMappingWorkbook.parse(new ByteArrayInputStream(out.toByteArray())))
                .containsExactly(new MappingRow("CEVA", "BOLLORE CHINA 1", "CHINA"));
    }
}
