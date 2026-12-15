package com.cmacgm.gbs.rst.api.timesheet.domain;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import org.springframework.data.domain.Persistable;

/**
 * One Domain Head person and position named by the Daily file.
 * Center Role does not change these rows. The merged occupancy lives on
 * {@link OrgSeat}.
 */
@Entity
@Table(name = "org_reported_domain_head")
public class OrgReportedDomainHead implements Persistable<OrgReportedDomainHead.Id> {

    @EmbeddedId
    private Id id;

    @Transient
    private boolean isNew = true;

    protected OrgReportedDomainHead() {
    }

    /**
     * Creates the file assignment.
     *
     * @param syncRunId Daily snapshot
     * @param ccgid occupant
     * @param positionId Timesheet position
     * @return row
     */
    public static OrgReportedDomainHead create(UUID syncRunId, String ccgid, String positionId) {
        OrgReportedDomainHead row = new OrgReportedDomainHead();
        row.id = new Id(syncRunId, ccgid, positionId);
        row.isNew = true;
        return row;
    }

    @Override
    public Id getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PrePersist
    @PostLoad
    void markNotNew() {
        this.isNew = false;
    }

    public UUID getSyncRunId() {
        return id.syncRunId;
    }

    public String getCcgid() {
        return id.ccgid;
    }

    public String getPositionId() {
        return id.positionId;
    }

    /**
     * Composite key.
     */
    @Embeddable
    public static class Id implements Serializable {

        @Column(name = "source_snapshot_id", nullable = false)
        private UUID syncRunId;

        @Column(nullable = false, length = 32)
        private String ccgid;

        @Column(name = "position_id", nullable = false, length = 80)
        private String positionId;

        protected Id() {
        }

        public Id(UUID syncRunId, String ccgid, String positionId) {
            this.syncRunId = syncRunId;
            this.ccgid = ccgid;
            this.positionId = positionId;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Id that)) {
                return false;
            }
            return Objects.equals(syncRunId, that.syncRunId)
                    && Objects.equals(ccgid, that.ccgid)
                    && Objects.equals(positionId, that.positionId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(syncRunId, ccgid, positionId);
        }
    }
}
