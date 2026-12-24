package com.cmacgm.gbs.rst.api.toolkit.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.HolidayView;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.SupportItemView;
import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.TeamSetupView;

/**
 * Read-only Toolkit latest state: approved Associated Data, canonical volume,
 * and related Exercises.
 */
public record ToolkitLatestStateView(
        ToolkitExerciseRefView sourceExercise,
        TeamSetupView teamSetup,
        List<SupportItemView> support,
        List<HolidayView> holidays,
        ToolkitVolumeSummaryView volumeSummary,
        List<ToolkitMonthlyVolumeView> monthlyVolumes,
        List<ToolkitDailyVolumeView> dailyVolumes,
        List<ToolkitSlotVolumeView> slotVolumes,
        List<ToolkitExerciseRefView> exercises) {

    /**
     * Compact Exercise identity for Toolkit detail.
     */
    public record ToolkitExerciseRefView(
            UUID id,
            String exerciseCode,
            String sizingMonth,
            String workflowStatus,
            Instant createdAt,
            Instant submittedAt,
            Instant validatedAt) {
    }

    /**
     * Canonical monthly actual on the Toolkit.
     */
    public record ToolkitMonthlyVolumeView(
            String month, BigDecimal actualVolume, BigDecimal commercialRatio) {
    }

    /**
     * Canonical daily actual on the Toolkit.
     */
    public record ToolkitDailyVolumeView(
            LocalDate volumeDate, BigDecimal actualVolume, BigDecimal dailyAdjustmentRatio) {
    }

    /**
     * Canonical slot actual on the Toolkit.
     */
    public record ToolkitSlotVolumeView(
            LocalDateTime slotStartAt, LocalDateTime slotEndAt, BigDecimal actualVolume) {
    }
}
