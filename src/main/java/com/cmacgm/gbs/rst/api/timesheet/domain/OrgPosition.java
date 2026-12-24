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
 * One Daily position node. The same Timesheet position id may exist once
 * per role (AGENT / SUPERVISOR / SR_MANAGER / DOMAIN_HEAD). Parents live on
 * {@link OrgPositionParent}.
 */
@Entity
@Table(name = "org_position")
public class OrgPosition implements Persistable<OrgPosition.Id> {

    @EmbeddedId
    private Id id;

    @Column(name = "center", nullable = false, length = 120, columnDefinition = "varchar(120) not null default ''")
    private String center = "";

    @Transient
    private boolean isNew = true;

    protected OrgPosition() {
    }

    /**
     * Creates a position node.
     *
     * @param syncRunId Daily run
     * @param positionId Timesheet position
     * @param roleType AGENT / SUPERVISOR / SR_MANAGER / DOMAIN_HEAD / LOCAL_TRANSFORMATION_HEAD
     * @return row
     */
    public static OrgPosition create(UUID syncRunId, String positionId, String roleType) {
        return create(syncRunId, positionId, roleType, "");
    }

    /**
     * Creates a position node with its Center. MyHR stores the mapped Position
     * Report Country here so vacant seats still belong to a Center.
     *
     * @param syncRunId snapshot
     * @param positionId position
     * @param roleType role
     * @param center GBS Center, or blank when unknown
     * @return row
     */
    public static OrgPosition create(UUID syncRunId, String positionId, String roleType, String center) {
        OrgPosition row = new OrgPosition();
        row.id = new Id(syncRunId, positionId, roleType);
        row.center = center == null ? "" : center.trim();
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

    public String getPositionId() {
        return id.positionId;
    }

    public String getRoleType() {
        return id.roleType;
    }

    public String getCenter() {
        return center;
    }

    /**
     * Composite key.
     */
    @Embeddable
    public static class Id implements Serializable {

        @Column(name = "source_snapshot_id", nullable = false)
        private UUID syncRunId;

        @Column(name = "position_id", nullable = false, length = 80)
        private String positionId;

        @Column(name = "role_type", nullable = false, length = 40)
        private String roleType;

        protected Id() {
        }

        public Id(UUID syncRunId, String positionId, String roleType) {
            this.syncRunId = syncRunId;
            this.positionId = positionId;
            this.roleType = roleType;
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
                    && Objects.equals(positionId, that.positionId)
                    && Objects.equals(roleType, that.roleType);
        }

        @Override
        public int hashCode() {
            return Objects.hash(syncRunId, positionId, roleType);
        }
    }
}
