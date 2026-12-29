package com.cmacgm.gbs.rst.api.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lists every write endpoint. A new one fails this test until it is added here, so
 * whether it writes an audit event is decided and not forgotten.
 */
class AuditedEndpointsTests {

    private static final Set<String> RECORDED = Set.of(
            "ApprovalController.approve", "ApprovalController.returnToSupervisor",
            "ClusterController.create", "ClusterController.delete", "ClusterController.update",
            "CycleTimeController.createManual", "CycleTimeController.patchSessionIncluded",
            "DatabaseController.restore", "DatabaseController.undo",
            "DelegationController.assign", "DelegationController.create", "DelegationController.revoke",
            "DomainHeadController.save",
            "ExerciseAssociatedDataController.createSupport", "ExerciseAssociatedDataController.deleteSupport",
            "ExerciseAssociatedDataController.importCalendar", "ExerciseAssociatedDataController.importDaily",
            "ExerciseAssociatedDataController.importMonthly", "ExerciseAssociatedDataController.importSlot",
            "ExerciseAssociatedDataController.importSupport", "ExerciseAssociatedDataController.putCalendar",
            "ExerciseAssociatedDataController.putDaily", "ExerciseAssociatedDataController.putMonthly",
            "ExerciseAssociatedDataController.putSlot", "ExerciseAssociatedDataController.putTeamSetup",
            "ExerciseAssociatedDataController.updateSupport",
            "ExerciseController.clearCommittedResults", "ExerciseController.clearSlotPeriod",
            "ExerciseController.clearTmsPeriod", "ExerciseController.create", "ExerciseController.delete",
            "ExerciseController.refreshToolkit", "ExerciseController.submit", "ExerciseController.updatePeriods",
            "ExerciseController.updateSlotPeriod", "ExerciseController.updateTmsPeriod",
            "MailPreferenceController.save",
            "RegionAdminController.create", "RegionAdminController.delete", "RegionAdminController.update",
            "ScenarioController.commit", "ScenarioController.create", "ScenarioController.delete",
            "ScenarioController.markOfficial", "ScenarioController.updateIdentity",
            "SourceDataController.confirmSwitch", "SourceDataController.deleteSite", "SourceDataController.saveSite",
            "SourceDataController.startSharePoint", "SourceDataController.updateCenter",
            "SourceDataController.uploadMyHr", "SourceDataController.uploadSharedKpi",
            "SupportCategoryAdminController.create", "SupportCategoryAdminController.delete",
            "SupportCategoryAdminController.reorder", "SupportCategoryAdminController.update",
            "TimesheetSyncController.saveAlert", "TimesheetSyncController.startSharePoint",
            "TimesheetSyncController.upload",
            "TmsSessionController.discard", "TmsSessionController.end", "TmsSessionController.pause",
            "TmsSessionController.resume", "TmsSessionController.start",
            "TmsTeamController.disable", "TmsTeamController.enable",
            "ToolkitController.addSubtask", "ToolkitController.create", "ToolkitController.disable",
            "ToolkitController.disableSubtask", "ToolkitController.enable", "ToolkitController.enableSubtask",
            "ToolkitController.renameSubtask", "ToolkitController.update");

    private static final Set<String> NOT_RECORDED = Set.of(
            // These read or calculate and save nothing.
            "DatabaseController.inspect",
            "ExerciseAssociatedDataController.previewDailyImport",
            "ExerciseAssociatedDataController.previewMonthlyImport",
            "ExerciseAssociatedDataController.previewSlotImport",
            "ExerciseController.submitPreview",
            "ScenarioController.previewSizing",
            "ScenarioController.runSlot",
            // Sends a message to the caller and saves nothing.
            "SystemController.sendTestMail",
            // The file has no effect until a manual Cycle Time uses it, and that event names it.
            "CycleTimeController.uploadSupportFile");

    @Test
    void everyWriteEndpointIsClassified() throws Exception {
        Set<String> known = new TreeSet<>(RECORDED);
        known.addAll(NOT_RECORDED);

        assertThat(writeEndpoints()).containsExactlyInAnyOrderElementsOf(known);
        assertThat(known).hasSize(RECORDED.size() + NOT_RECORDED.size());
    }

    private static Set<String> writeEndpoints() throws ClassNotFoundException {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<String> found = new TreeSet<>();
        for (var bean : scanner.findCandidateComponents("com.cmacgm.gbs.rst.api")) {
            Class<?> type = ClassUtils.forName(bean.getBeanClassName(), null);
            for (var method : type.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping != null && !Arrays.asList(mapping.method()).contains(RequestMethod.GET)) {
                    found.add(type.getSimpleName() + "." + method.getName());
                }
            }
        }
        return found;
    }
}
