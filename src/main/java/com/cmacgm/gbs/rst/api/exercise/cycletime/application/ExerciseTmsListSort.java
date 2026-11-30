package com.cmacgm.gbs.rst.api.exercise.cycletime.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.common.paging.ListSort;
import com.cmacgm.gbs.rst.api.exercise.cycletime.persistence.ExerciseTmsSessionRepository.ExerciseTmsSessionRow;

/**
 * Column sort for Embedded TMS. Column ids match the session table.
 */
public final class ExerciseTmsListSort {

    private static final Set<String> FIELDS = Set.of(
            "id",
            "toolkitName",
            "subtaskName",
            "startedAt",
            "endedAt",
            "duration",
            "cycleTime",
            "reference",
            "volume");

    private static final Set<String> TEXT = Set.of("id", "toolkitName", "subtaskName", "reference");

    private static final Map<String, Function<ExerciseTmsSessionRow, ?>> KEYS = Map.of(
            "id", ExerciseTmsSessionRow::getSessionNo,
            "toolkitName", ExerciseTmsSessionRow::getToolkitName,
            "subtaskName", ExerciseTmsSessionRow::getSubtaskName,
            "startedAt", ExerciseTmsSessionRow::getStartedAt,
            "endedAt", ExerciseTmsSessionRow::getEndedAt,
            "duration", ExerciseTmsSessionRow::getNetDurationSeconds,
            "cycleTime", ExerciseTmsListSort::cycleTime,
            "reference", ExerciseTmsSessionRow::getReference,
            "volume", ExerciseTmsSessionRow::getProcessedVolume);

    private ExerciseTmsListSort() {
    }

    public static List<ExerciseTmsSessionRow> order(
            List<ExerciseTmsSessionRow> items, String sort, String direction) {
        return ListSort.order(items, sort, direction, FIELDS, TEXT, KEYS);
    }

    private static Double cycleTime(ExerciseTmsSessionRow row) {
        return SystemCycleTimeBaselineWriter.secondsPerUnit(row.getProcessedVolume(), row.getNetDurationSeconds());
    }
}
