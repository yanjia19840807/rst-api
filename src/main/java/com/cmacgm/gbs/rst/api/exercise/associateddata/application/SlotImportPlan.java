package com.cmacgm.gbs.rst.api.exercise.associateddata.application;

import java.time.LocalDate;
import java.util.List;

import com.cmacgm.gbs.rst.api.exercise.associateddata.api.dto.SlotVolumeRequest;

/**
 * Inferred Slot Period and grid from an imported sheet.
 */
public record SlotImportPlan(
        LocalDate startDate,
        short weeks,
        int fileRowCount,
        List<SlotVolumeRequest> grid) {

    public int totalSlots() {
        return grid.size();
    }

    public int paddedCount() {
        return grid.size() - fileRowCount;
    }

    public int blankVolumeCount() {
        int blank = 0;
        for (SlotVolumeRequest row : grid) {
            if (row.actualVolume() == null) {
                blank++;
            }
        }
        return blank;
    }
}
