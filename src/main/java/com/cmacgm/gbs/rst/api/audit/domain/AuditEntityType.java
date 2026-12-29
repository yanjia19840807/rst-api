package com.cmacgm.gbs.rst.api.audit.domain;

/**
 * Aggregate that an {@link AuditEvent} belongs to.
 */
public enum AuditEntityType {
    TMS_SESSION,
    EXERCISE,
    TOOLKIT,
    TOOLKIT_SUBTASK,
    TIMESHEET_SYNC,
    CENTER_SOURCE,
    SITE_MAPPING,
    SYNC_ALERT,
    CENTER_LTH,
    CENTER_DOMAIN_HEAD,
    SUPPORT_CATEGORY,
    REGION,
    CLUSTER,
    MAIL_PREFERENCE,
    DELEGATION,
    DATABASE
}
