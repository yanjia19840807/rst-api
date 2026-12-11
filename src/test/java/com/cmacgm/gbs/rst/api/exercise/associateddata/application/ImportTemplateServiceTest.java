package com.cmacgm.gbs.rst.api.exercise.associateddata.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.cmacgm.gbs.rst.api.exercise.associateddata.application.ImportTemplateService.Kind;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphProperties;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.cmacgm.gbs.rst.api.mail.application.MailProperties;
import com.cmacgm.gbs.rst.api.timesheet.config.TimesheetSharePointProperties;

class ImportTemplateServiceTest {

    @Test
    void download_fallsBackToGeneratedBlankWhenGraphCredentialsMissing() {
        MicrosoftGraphProperties graphOff = new MicrosoftGraphProperties(null, "", "", "");
        TimesheetSharePointProperties sharePoint = new TimesheetSharePointProperties(null, null, null);
        ImportTemplateService templates = new ImportTemplateService(
                sharePoint,
                graphOff,
                new MicrosoftGraphService(graphOff, sharePoint, new MailProperties(false, null, null)),
                new HolidayExcelService(),
                new VolumeExcelService(),
                new SupportExcelService());

        for (Kind kind : Kind.values()) {
            byte[] body = templates.download(kind);
            assertTrue(body.length > 0, kind.fileName());
        }
    }

    @Test
    void download_doesNotReadTheSupportTemplateFromSharePoint() {
        MicrosoftGraphProperties graphOn = new MicrosoftGraphProperties("name", "tenant", "client", "secret");
        TimesheetSharePointProperties sharePoint = new TimesheetSharePointProperties(null, null, null);
        List<String> fetched = new ArrayList<>();
        MicrosoftGraphService graph = new MicrosoftGraphService(
                graphOn, sharePoint, new MailProperties(false, null, null)) {
            @Override
            public byte[] getFileBytes(String folderPath, String fileName) {
                fetched.add(fileName);
                return new byte[] {9};
            }
        };
        ImportTemplateService templates = new ImportTemplateService(
                sharePoint,
                graphOn,
                graph,
                new HolidayExcelService(),
                new VolumeExcelService(),
                new SupportExcelService());

        byte[] support = templates.download(Kind.SUPPORT);

        assertTrue(support.length > 1);
        assertEquals(List.of(), fetched);
        assertEquals(9, templates.download(Kind.CALENDAR)[0]);
        assertEquals(List.of(Kind.CALENDAR.fileName()), fetched);
    }
}
