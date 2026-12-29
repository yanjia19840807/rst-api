package com.cmacgm.gbs.rst.api.audit.application;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.audit.domain.AuditEntityType;
import com.cmacgm.gbs.rst.api.delegation.domain.Delegation;
import com.cmacgm.gbs.rst.api.domainhead.domain.CenterDomainHead;
import com.cmacgm.gbs.rst.api.domainhead.domain.CenterLth;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.geography.domain.GeoCluster;
import com.cmacgm.gbs.rst.api.geography.domain.GeoRegion;
import com.cmacgm.gbs.rst.api.supportcategory.domain.SupportCategory;
import com.cmacgm.gbs.rst.api.timesheet.domain.SourceSnapshot;
import com.cmacgm.gbs.rst.api.tms.domain.TmsSession;
import com.cmacgm.gbs.rst.api.toolkit.domain.Toolkit;
import com.cmacgm.gbs.rst.api.toolkit.domain.ToolkitSubtask;
import jakarta.persistence.EntityNotFoundException;

/**
 * The business row an audit event is about, with the name shown on the audit page.
 *
 * @param type aggregate
 * @param id business id
 * @param name name right now
 */
public record AuditObject(AuditEntityType type, UUID id, String name) {

    public static AuditObject session(TmsSession session) {
        return new AuditObject(
                AuditEntityType.TMS_SESSION, session.getId(), join(session.getSessionNo(), toolkitName(session)));
    }

    public static AuditObject exercise(RstExercise exercise) {
        return new AuditObject(AuditEntityType.EXERCISE, exercise.getId(), exercise.getExerciseCode());
    }

    public static AuditObject toolkit(Toolkit toolkit) {
        return toolkit(toolkit.getId(), toolkit.getName());
    }

    public static AuditObject toolkit(UUID id, String name) {
        return new AuditObject(AuditEntityType.TOOLKIT, id, name);
    }

    public static AuditObject subtask(Toolkit toolkit, ToolkitSubtask subtask) {
        return new AuditObject(
                AuditEntityType.TOOLKIT_SUBTASK, subtask.getId(), join(toolkit.getName(), subtask.getName()));
    }

    public static AuditObject sync(SourceSnapshot run) {
        String file = run.getSourceFileName();
        return new AuditObject(
                AuditEntityType.TIMESHEET_SYNC,
                run.getId(),
                file != null && !file.isBlank() ? file : join(run.getCenter(), sourceName(run.getKind())));
    }

    /** Timesheet, MyHR and SKPI imports share one object type, so the name tells them apart. */
    static String sourceName(String kind) {
        return switch (kind == null ? "" : kind) {
            case "DAILY" -> "Timesheet Daily";
            case "MONTHLY" -> "Timesheet Monthly";
            case "MYHR" -> "MyHR";
            case "SHARED_KPI" -> "SKPI";
            default -> kind;
        };
    }

    public static AuditObject centerLth(CenterLth row) {
        return new AuditObject(AuditEntityType.CENTER_LTH, row.getId(), row.getCenter());
    }

    public static AuditObject domainHead(CenterDomainHead row) {
        return new AuditObject(
                AuditEntityType.CENTER_DOMAIN_HEAD, row.getId(), join(row.getCenter(), row.getDomain()));
    }

    public static AuditObject category(SupportCategory category) {
        return new AuditObject(AuditEntityType.SUPPORT_CATEGORY, category.getId(), category.getName());
    }

    public static AuditObject region(GeoRegion region) {
        return new AuditObject(AuditEntityType.REGION, region.getId(), region.getName());
    }

    public static AuditObject cluster(GeoCluster cluster) {
        return new AuditObject(AuditEntityType.CLUSTER, cluster.getId(), cluster.getName());
    }

    public static AuditObject delegation(Delegation row) {
        return new AuditObject(
                AuditEntityType.DELEGATION, row.getId(), join(row.getSubjectPositionId(), row.getDelegateName()));
    }

    /**
     * @param center GBS center, which is the key of the source configuration
     * @return object
     */
    public static AuditObject centerSource(String center) {
        return keyed(AuditEntityType.CENTER_SOURCE, center, center);
    }

    /**
     * @param gbsSite SKPI office, which is the key of the mapping
     * @return object
     */
    public static AuditObject siteMapping(String gbsSite) {
        return keyed(AuditEntityType.SITE_MAPPING, gbsSite, gbsSite);
    }

    /**
     * @return the single failure-alert configuration
     */
    public static AuditObject syncAlert() {
        return keyed(AuditEntityType.SYNC_ALERT, "source_alert", "Sync failure alert");
    }

    /**
     * @param ccgid owner of the switches
     * @return object
     */
    public static AuditObject mailPreference(String ccgid) {
        return keyed(AuditEntityType.MAIL_PREFERENCE, ccgid, ccgid);
    }

    /**
     * @param fileName downloaded backup
     * @return object
     */
    public static AuditObject backup(String fileName) {
        return new AuditObject(AuditEntityType.DATABASE, UUID.randomUUID(), fileName);
    }

    /** Rows keyed by text have no UUID. The same key always gives the same id. */
    private static AuditObject keyed(AuditEntityType type, String key, String name) {
        UUID id = UUID.nameUUIDFromBytes((type.name() + ":" + key).getBytes(StandardCharsets.UTF_8));
        return new AuditObject(type, id, name);
    }

    private static String toolkitName(TmsSession session) {
        try {
            Toolkit toolkit = session.getToolkit();
            return toolkit == null ? null : toolkit.getName();
        } catch (EntityNotFoundException ex) {
            return null;
        }
    }

    private static String join(String... parts) {
        return Arrays.stream(parts)
                .filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining(" · "));
    }
}
