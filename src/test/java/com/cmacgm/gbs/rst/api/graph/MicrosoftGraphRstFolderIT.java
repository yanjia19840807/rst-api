package com.cmacgm.gbs.rst.api.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.cmacgm.gbs.rst.api.exercise.associateddata.application.HolidayExcelService;
import com.cmacgm.gbs.rst.api.exercise.associateddata.application.ImportTemplateService;
import com.cmacgm.gbs.rst.api.exercise.associateddata.application.SupportExcelService;
import com.cmacgm.gbs.rst.api.exercise.associateddata.application.VolumeExcelService;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphModels.GraphDriveItem;
import com.cmacgm.gbs.rst.api.mail.application.MailProperties;
import com.cmacgm.gbs.rst.api.timesheet.config.TimesheetSharePointProperties;

/**
 * Live Graph write into the UAT RST output folders. Skips when tenant/secret are absent.
 *
 * <p>SharePoint:
 * {@code /sites/CMA-SharedKPIAutomation/Timesheet/4.RST/{0.DEV,1.SIT,2.UAT,2.5.PRE,3.Production}}
 */
class MicrosoftGraphRstFolderIT {

    static final List<String> ENV_ROOTS = List.of(
            "4.RST/0.DEV",
            "4.RST/1.SIT",
            "4.RST/2.UAT",
            "4.RST/2.5.PRE",
            "4.RST/3.Production");
    static final List<String> ENV_SUBFOLDERS = List.of(
            "Daily",
            "Monthly",
            "Template",
            "Manual/Timesheet",
            "Manual/Volume",
            "Manual/Calendar",
            "Manual/Support",
            "Manual/CycleTime");
    static final String DAILY_FOLDER = "4.RST/2.UAT/Daily";
    static final String MONTHLY_FOLDER = "4.RST/2.UAT/Monthly";
    static final List<String> TEMPLATE_FOLDERS = ENV_ROOTS.stream()
            .map(root -> root + "/Template")
            .toList();
    static final String DAILY_FILE = "Daily Report of 20260727(GBS CHINA).xlsx";
    static final String MONTHLY_FILE = "Monthly Report of 202606(GBS CHINA).xlsx";
    static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private static final Map<String, String> DOT_ENV = new HashMap<>();

    @BeforeAll
    static void loadLocalEnv() throws Exception {
        for (Path candidate : List.of(Path.of(".env"), Path.of("rst-api/.env"))) {
            if (!Files.isRegularFile(candidate)) {
                continue;
            }
            for (String line : Files.readAllLines(candidate, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.contains("=")) {
                    continue;
                }
                int split = trimmed.indexOf('=');
                String key = trimmed.substring(0, split).trim();
                String value = trimmed.substring(split + 1).trim();
                if ((value.startsWith("\"") && value.endsWith("\""))
                        || (value.startsWith("'") && value.endsWith("'"))) {
                    value = value.substring(1, value.length() - 1);
                }
                DOT_ENV.putIfAbsent(key, value);
            }
        }
    }

    @Test
    void writesProbeFileToManualFolder() {
        MicrosoftGraphService graph = liveGraph();
        assumeTrue(graph != null, "Microsoft Graph credentials are incomplete.");

        TimesheetSharePointProperties sharePoint = liveSharePoint();
        String folder = sharePoint.manualTimesheetFolder();
        GraphDriveItem folderItem = graph.ensureFolder(folder);
        assertThat(folderItem.isFolder()).as(folder + " must be a folder").isTrue();

        String fileName = "rst-graph-write-probe.txt";
        byte[] body = ("rst-api write probe " + Instant.now()).getBytes(StandardCharsets.UTF_8);
        GraphDriveItem uploaded = graph.putDriveItemContent(
                folder, fileName, body, MediaType.TEXT_PLAIN);
        assertThat(uploaded.name()).isEqualTo(fileName);
        assertThat(uploaded.isFile()).isTrue();
        assertThat(uploaded.size()).isEqualTo(body.length);
        assertThat(graph.getFileBytes(folder, fileName)).isEqualTo(body);
    }

    @Test
    void uploadsTimesheetReportsToUatFolders() throws Exception {
        Path daily = localReport(DAILY_FILE);
        Path monthly = localReport(MONTHLY_FILE);
        assumeTrue(daily != null, "Daily workbook not found under rst-material/Timesheet");
        assumeTrue(monthly != null, "Monthly workbook not found under rst-material/Timesheet");

        MicrosoftGraphService graph = liveGraph();
        assumeTrue(graph != null, "Microsoft Graph credentials are incomplete.");

        GraphDriveItem dailyFolder = graph.getDriveItem(DAILY_FOLDER);
        assertThat(dailyFolder.isFolder()).as("Daily path must be a folder").isTrue();
        GraphDriveItem monthlyFolder = graph.getDriveItem(MONTHLY_FOLDER);
        assertThat(monthlyFolder.isFolder()).as("Monthly path must be a folder").isTrue();

        byte[] dailyBytes = Files.readAllBytes(daily);
        GraphDriveItem uploadedDaily = graph.putDriveItemContent(
                DAILY_FOLDER, DAILY_FILE, dailyBytes, XLSX);
        assertThat(uploadedDaily.name()).isEqualTo(DAILY_FILE);
        assertThat(uploadedDaily.isFile()).isTrue();
        assertThat(uploadedDaily.size()).isPositive();

        byte[] monthlyBytes = Files.readAllBytes(monthly);
        GraphDriveItem uploadedMonthly = graph.putDriveItemContent(
                MONTHLY_FOLDER, MONTHLY_FILE, monthlyBytes, XLSX);
        assertThat(uploadedMonthly.name()).isEqualTo(MONTHLY_FILE);
        assertThat(uploadedMonthly.isFile()).isTrue();
        assertThat(uploadedMonthly.size()).isPositive();

        assertThat(graph.getChildrenByFolderPath(DAILY_FOLDER))
                .extracting(GraphDriveItem::name)
                .contains(DAILY_FILE);
        assertThat(graph.getChildrenByFolderPath(MONTHLY_FOLDER))
                .extracting(GraphDriveItem::name)
                .contains(MONTHLY_FILE);
    }

    @Test
    void createsTemplateFolderAndUploadsImportTemplates() {
        MicrosoftGraphService graph = liveGraph();
        assumeTrue(graph != null, "Microsoft Graph credentials are incomplete.");

        for (String root : ENV_ROOTS) {
            for (String sub : ENV_SUBFOLDERS) {
                GraphDriveItem folder = graph.ensureFolder(root + "/" + sub);
                assertThat(folder.isFolder()).as(root + "/" + sub + " must be a folder").isTrue();
            }
        }

        HolidayExcelService holidays = new HolidayExcelService();
        VolumeExcelService volumes = new VolumeExcelService();
        SupportExcelService support = new SupportExcelService();
        Map<ImportTemplateService.Kind, byte[]> templates = new HashMap<>();
        for (ImportTemplateService.Kind kind : ImportTemplateService.Kind.values()) {
            templates.put(kind, switch (kind) {
                case CALENDAR -> holidays.exportBlank();
                case VOLUME_MONTHLY -> volumes.exportMonthlyBlank();
                case VOLUME_DAILY -> volumes.exportDailyBlank();
                case VOLUME_SLOT -> volumes.exportSlotBlank();
                case SUPPORT -> support.exportBlank();
            });
        }

        for (String folderPath : TEMPLATE_FOLDERS) {
            GraphDriveItem folder = graph.ensureFolder(folderPath);
            assertThat(folder.isFolder()).as(folderPath + " must be a folder").isTrue();
            for (ImportTemplateService.Kind kind : ImportTemplateService.Kind.values()) {
                GraphDriveItem uploaded = graph.putDriveItemContent(
                        folderPath, kind.fileName(), templates.get(kind), XLSX);
                assertThat(uploaded.name()).isEqualTo(kind.fileName());
                assertThat(uploaded.isFile()).isTrue();
            }
            assertThat(graph.getChildrenByFolderPath(folderPath))
                    .extracting(GraphDriveItem::name)
                    .contains(
                            ImportTemplateService.Kind.CALENDAR.fileName(),
                            ImportTemplateService.Kind.VOLUME_MONTHLY.fileName(),
                            ImportTemplateService.Kind.VOLUME_DAILY.fileName(),
                            ImportTemplateService.Kind.VOLUME_SLOT.fileName(),
                            ImportTemplateService.Kind.SUPPORT.fileName());
        }
    }

    /**
     * Replaces the Calendar and Volume templates that now carry an Instructions sheet.
     * Support is left as-is. UAT downloads templates from {@code 4.RST/3.Production/Template}.
     */
    @Test
    void uploadsRevisedImportTemplates() throws Exception {
        MicrosoftGraphService graph = liveGraph();
        assumeTrue(graph != null, "Microsoft Graph credentials are incomplete.");

        HolidayExcelService holidays = new HolidayExcelService();
        VolumeExcelService volumes = new VolumeExcelService();
        Map<ImportTemplateService.Kind, byte[]> templates = Map.of(
                ImportTemplateService.Kind.CALENDAR, holidays.exportBlank(),
                ImportTemplateService.Kind.VOLUME_MONTHLY, volumes.exportMonthlyBlank(),
                ImportTemplateService.Kind.VOLUME_DAILY, volumes.exportDailyBlank(),
                ImportTemplateService.Kind.VOLUME_SLOT, volumes.exportSlotBlank());

        for (String folderPath : TEMPLATE_FOLDERS) {
            GraphDriveItem folder = graph.ensureFolder(folderPath);
            assertThat(folder.isFolder()).as(folderPath + " must be a folder").isTrue();
            for (Map.Entry<ImportTemplateService.Kind, byte[]> entry : templates.entrySet()) {
                String fileName = entry.getKey().fileName();
                byte[] body = entry.getValue();
                GraphDriveItem uploaded = graph.putDriveItemContent(folderPath, fileName, body, XLSX);
                byte[] roundTrip = graph.getFileBytes(folderPath, fileName);
                boolean instructions;
                String firstSheet;
                String note;
                try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(roundTrip))) {
                    instructions = workbook.getSheet("Instructions") != null;
                    firstSheet = workbook.getSheetAt(0).getSheetName();
                    note = instructions
                            ? workbook.getSheet("Instructions").getRow(0).getCell(0).getStringCellValue()
                            : "";
                }
                assertThat(uploaded.name()).isEqualTo(fileName);
                assertThat(uploaded.isFile()).isTrue();
                assertThat(instructions).as(folderPath + "/" + fileName).isTrue();
                assertThat(firstSheet).isNotEqualTo("Instructions");
                assertThat(note).contains("ignored on import");
            }
        }
    }


    private static MicrosoftGraphService liveGraph() {
        assumeTrue(hasText(env("AZURE_TENANT_ID")) || hasText(env("MS_GRAPH_TENANT_ID")),
                "Set AZURE_TENANT_ID in rst-api/.env");
        assumeTrue(hasText(env("MS_GRAPH_CLIENT_SECRET")), "Set MS_GRAPH_CLIENT_SECRET in rst-api/.env");
        MicrosoftGraphProperties properties = new MicrosoftGraphProperties(
                envOr("MS_GRAPH_SECRET_NAME", "timesheet-prd-microsoft-graph-credentials"),
                envOr("MS_GRAPH_TENANT_ID", env("AZURE_TENANT_ID")),
                envOr("MS_GRAPH_CLIENT_ID", "2b5ec0be-1344-4161-80f5-b7674d74f019"),
                env("MS_GRAPH_CLIENT_SECRET"));
        if (!properties.hasCredentials()) {
            return null;
        }
        TimesheetSharePointProperties sharePoint = liveSharePoint();
        return new MicrosoftGraphService(
                properties,
                sharePoint,
                new MailProperties(false, null, envOr("MAIL_FROM", "GBS.TIMESHEET@cma-cgm.com")));
    }

    private static TimesheetSharePointProperties liveSharePoint() {
        return new TimesheetSharePointProperties(
                envOr("TIMESHEET_SHAREPOINT_SITE", "https://cmacgmgroup.sharepoint.com/sites/CMA-SharedKPIAutomation"),
                envOr("TIMESHEET_SHAREPOINT_LIBRARY", "Timesheet"),
                envOr("TIMESHEET_SHAREPOINT_ROOT", "4.RST/2.UAT"));
    }

    private static Path localReport(String fileName) {
        for (Path candidate : List.of(
                Path.of("../rst-material/Timesheet").resolve(fileName),
                Path.of("rst-material/Timesheet").resolve(fileName),
                Path.of("/Users/yanjia/Code/cma-cgm/RST/Projects/rst-material/Timesheet")
                        .resolve(fileName))) {
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static String env(String key) {
        String fromProcess = System.getenv(key);
        if (hasText(fromProcess)) {
            return fromProcess;
        }
        String fromDotEnv = DOT_ENV.get(key);
        return fromDotEnv == null ? "" : fromDotEnv;
    }

    private static String envOr(String key, String fallback) {
        String value = env(key);
        return hasText(value) ? value : fallback;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
