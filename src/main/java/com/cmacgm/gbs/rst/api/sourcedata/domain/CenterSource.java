package com.cmacgm.gbs.rst.api.sourcedata.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Which source one center uses. A center is either Timesheet or MyHR + SKPI.
 */
@Entity
@Table(name = "center_source")
public class CenterSource {

    public static final String TIMESHEET = "TIMESHEET";
    public static final String MYHR_SKPI = "MYHR_SKPI";

    @Id
    @Column(nullable = false, length = 120)
    private String center;

    @Column(name = "source_mode", nullable = false, length = 16)
    private String sourceMode;

    @Column(name = "pending_source_mode", length = 16)
    private String pendingSourceMode;

    @Column(name = "pending_org_ready", nullable = false)
    private boolean pendingOrgReady;

    @Column(name = "pending_kpi_ready", nullable = false)
    private boolean pendingKpiReady;

    protected CenterSource() {
    }

    /**
     * @param center canonical GBS center
     * @param sourceMode TIMESHEET or MYHR_SKPI
     * @return row
     */
    public static CenterSource create(String center, String sourceMode) {
        CenterSource row = new CenterSource();
        row.center = center;
        row.sourceMode = sourceMode;
        return row;
    }

    /**
     * @param sourceMode TIMESHEET or MYHR_SKPI
     */
    public void setSourceMode(String sourceMode) {
        this.sourceMode = sourceMode;
    }

    /**
     * Records a switch that stays unread until both kinds of that source sync and an
     * ADMIN confirms it.
     * Saving the same pending mode again keeps the kinds already synced.
     *
     * @param mode TIMESHEET or MYHR_SKPI
     */
    public void markPending(String mode) {
        if (mode != null && mode.equals(pendingSourceMode)) {
            return;
        }
        pendingSourceMode = mode;
        pendingOrgReady = false;
        pendingKpiReady = false;
    }

    /**
     * @return true when both kinds of the pending source have synced and an ADMIN may switch
     */
    public boolean readyToSwitch() {
        return pendingSourceMode != null && pendingOrgReady && pendingKpiReady;
    }

    /**
     * Drops a pending switch and the kinds already synced for it.
     */
    public void clearPending() {
        pendingSourceMode = null;
        pendingOrgReady = false;
        pendingKpiReady = false;
    }

    public void setPendingOrgReady(boolean pendingOrgReady) {
        this.pendingOrgReady = pendingOrgReady;
    }

    public void setPendingKpiReady(boolean pendingKpiReady) {
        this.pendingKpiReady = pendingKpiReady;
    }

    public String getCenter() {
        return center;
    }

    public String getSourceMode() {
        return sourceMode;
    }

    public String getPendingSourceMode() {
        return pendingSourceMode;
    }

    public boolean isPendingOrgReady() {
        return pendingOrgReady;
    }

    public boolean isPendingKpiReady() {
        return pendingKpiReady;
    }
}
