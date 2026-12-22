package com.cmacgm.gbs.rst.api.forecast;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.cmacgm.gbs.rst.api.exercise.associateddata.application.ExerciseVolumeTrainingService;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.ExerciseTeamSetup;
import com.cmacgm.gbs.rst.api.exercise.associateddata.domain.HolidayDays;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseHolidayRepository;
import com.cmacgm.gbs.rst.api.exercise.associateddata.persistence.ExerciseTeamSetupRepository;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.exercise.application.ExerciseAccess;
import com.cmacgm.gbs.rst.api.exercise.domain.RstExercise;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.DailyActual;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.DailyForecastPointDto;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.DailyForecastRequest;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.DailyForecastResponse;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.DailyFuture;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.ForecastPointDto;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.MonthlyActual;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.MonthlyForecastRequest;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.MonthlyForecastResponse;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.MonthlyFuture;
import com.cmacgm.gbs.rst.api.common.workingdays.HolidayDayKind;
import com.cmacgm.gbs.rst.api.common.workingdays.WeekendCode;
import com.cmacgm.gbs.rst.api.common.workingdays.WorkingDaysCalculator;
import com.cmacgm.gbs.rst.api.common.workingdays.WorkingDaysCalculator.MonthDayCounts;
import com.cmacgm.gbs.rst.api.common.workingdays.WorkingDaysCalculator.VolumeDayFlags;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.ForecastPoint;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.ForecastRun;
import com.cmacgm.gbs.rst.api.exercise.scenario.domain.Scenario;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.ForecastRunRepository;
import com.cmacgm.gbs.rst.api.exercise.scenario.persistence.ScenarioRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.cmacgm.gbs.rst.api.exercise.scenario.api.dto.ForecastBundleView;
import com.cmacgm.gbs.rst.api.exercise.scenario.api.dto.ForecastPointView;
import com.cmacgm.gbs.rst.api.exercise.scenario.api.dto.ForecastView;
import com.cmacgm.gbs.rst.api.exercise.scenario.api.dto.PersistedForecastIds;
import com.cmacgm.gbs.rst.api.toolkit.application.ToolkitVolumeService;
import com.cmacgm.gbs.rst.api.toolkit.application.ToolkitVolumeService.TrainingPoint;

/**
 * Orchestrates Forecast: Calendar + Volume → Python SARIMAX.
 * Preview paths compute without persisting; commit persists a single snapshot.
 */
@Service
public class ForecastOrchestrationService {

    private static final int FUTURE_MONTHS = 3;

    private final ForecastProperties properties;
    private final ForecastClient forecastClient;
    private final ExerciseAccess exercises;
    private final ScenarioRepository scenarios;
    private final ForecastRunRepository forecastRuns;
    private final ExerciseVolumeTrainingService volumeTraining;
    private final ExerciseHolidayRepository holidays;
    private final ExerciseTeamSetupRepository teamSetups;
    private final WorkingDaysCalculator workingDaysCalculator;
    private final Clock clock;

    /**
     * Creates the orchestration service.
     */
    public ForecastOrchestrationService(
            ForecastProperties properties,
            ForecastClient forecastClient,
            ExerciseAccess exercises,
            ScenarioRepository scenarios,
            ForecastRunRepository forecastRuns,
            ExerciseVolumeTrainingService volumeTraining,
            ExerciseHolidayRepository holidays,
            ExerciseTeamSetupRepository teamSetups,
            WorkingDaysCalculator workingDaysCalculator,
            Clock clock) {
        this.properties = properties;
        this.forecastClient = forecastClient;
        this.exercises = exercises;
        this.scenarios = scenarios;
        this.forecastRuns = forecastRuns;
        this.volumeTraining = volumeTraining;
        this.holidays = holidays;
        this.teamSetups = teamSetups;
        this.workingDaysCalculator = workingDaysCalculator;
        this.clock = clock;
    }

    /**
     * Previews monthly forecast, then daily forecast when the Exercise has Daily Actual Volume.
     * Monthly is always required. An empty Daily Volume grid skips the daily model.
     * When daily rows exist, both gates run before either model call.
     */
    @Transactional(readOnly = true)
    public ForecastBundleView previewMonthlyAndDailyForecast(
            String ownerCcgid, UUID exerciseId, UUID scenarioId) {
        requireForecastEnabled();
        PreparedForecast prepared = prepareForecast(ownerCcgid, exerciseId, scenarioId);
        ForecastView monthly = forecastMonthly(ownerCcgid, scenarioId, prepared);
        ForecastView daily = prepared.includeDaily()
                ? forecastDaily(ownerCcgid, scenarioId, prepared)
                : null;
        return new ForecastBundleView(monthly, daily);
    }

    /**
     * Persists a forecast snapshot (caller must have cleared prior runs).
     *
     * @return persisted monthly and daily forecast run ids
     */
    @Transactional
    public PersistedForecastIds persistForecastBundle(
            UUID scenarioId, String ownerCcgid, ForecastBundleView bundle) {
        if (bundle == null || bundle.monthly() == null) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "forecast-bundle-required",
                    "Monthly forecast results are required to persist.");
        }
        Scenario scenario = scenarios.findById(scenarioId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "scenario-not-found", "The Scenario was not found."));
        RstExercise exercise = exercises.requireOwned(ownerCcgid, scenario.getExerciseId());
        String monthlyHash = ToolkitVolumeService.hashPoints(volumeTraining.assembleMonthly(exercise));
        ForecastRun monthly = forecastRuns.save(toEntity(scenarioId, ownerCcgid, bundle.monthly(), 1, monthlyHash));
        UUID dailyId = null;
        if (bundle.daily() != null) {
            String dailyHash = ToolkitVolumeService.hashPoints(volumeTraining.assembleDaily(exercise));
            ForecastRun daily = forecastRuns.save(toEntity(scenarioId, ownerCcgid, bundle.daily(), 2, dailyHash));
            dailyId = daily.getId();
        }
        return new PersistedForecastIds(monthly.getId(), dailyId);
    }

    /**
     * Loads monthly training, and daily training only when the Exercise has Daily Actual Volume.
     * The sizing-month monthly gate always runs before a model call. The daily last-day gate
     * runs in the same step when daily rows exist.
     */
    private PreparedForecast prepareForecast(String ownerCcgid, UUID exerciseId, UUID scenarioId) {
        RstExercise exercise = requireEditableDraft(ownerCcgid, exerciseId, scenarioId);
        YearMonth sizingMonth = YearMonth.from(exercise.getSizingMonth());
        YearMonth forecastMonth = sizingMonth.plusMonths(1);
        CalendarContext calendar = loadCalendar(exerciseId);

        List<TrainingPoint> monthlyAssembled = volumeTraining.assembleMonthly(exercise);
        List<MonthlyActual> monthlyHistory = buildMonthlyHistory(
                sizingMonth, monthlyAssembled, calendar.weekendCode(), calendar.nonWorkingHolidays());
        List<MonthlyFuture> monthlyFuture = buildMonthlyFuture(
                sizingMonth,
                monthlyHistory.getLast().commercialRatio(),
                calendar.weekendCode(),
                calendar.nonWorkingHolidays());

        boolean includeDaily = volumeTraining.hasExerciseDailyActual(exercise.getId());
        List<TrainingPoint> dailyAssembled = List.of();
        List<DailyActual> dailyHistory = List.of();
        List<DailyFuture> dailyFuture = List.of();
        if (includeDaily) {
            dailyAssembled = volumeTraining.assembleDaily(exercise);
            dailyHistory = buildDailyHistory(
                    exercise.getSizingMonth(),
                    dailyAssembled,
                    calendar.weekendCode(),
                    calendar.kinds());
            dailyFuture = buildDailyFuture(
                    dailyHistory.getLast().date(),
                    dailyHistory.getLast().dailyAdjustmentRatio(),
                    forecastMonth,
                    calendar.weekendCode(),
                    calendar.kinds());
        }
        return new PreparedForecast(
                includeDaily,
                monthlyAssembled,
                dailyAssembled,
                monthlyHistory,
                monthlyFuture,
                dailyHistory,
                dailyFuture,
                forecastMonth);
    }

    /**
     * Builds monthly forecast for a DRAFT scenario (not persisted).
     */
    private ForecastView forecastMonthly(String ownerCcgid, UUID scenarioId, PreparedForecast prepared) {
        List<TrainingPoint> assembled = prepared.monthlyAssembled();
        List<MonthlyActual> history = prepared.monthlyHistory();
        List<MonthlyFuture> future = prepared.monthlyFuture();

        MonthlyForecastRequest request = new MonthlyForecastRequest(
                history, future, properties.confidenceLevel());

        MonthlyForecastResponse response = forecastClient.forecastMonthly(request);

        Instant now = clock.instant();
        String method = response.model() != null && response.model().name() != null
                ? response.model().name() : "SARIMAX";
        String methodVersion = response.model() != null && response.model().version() != null
                ? response.model().version() : "unknown";
        LocalDate trainingFrom = response.model() != null && response.model().trainingStart() != null
                ? response.model().trainingStart() : history.getFirst().dateMonth();
        LocalDate trainingTo = response.model() != null && response.model().trainingEnd() != null
                ? response.model().trainingEnd()
                : history.getLast().dateMonth()
                        .withDayOfMonth(history.getLast().dateMonth().lengthOfMonth());

        String metadata = """
                {"level":"MONTHLY","historyMonths":%d,"futureMonths":%d,"confidenceLevel":%s,"durationMs":%d,"reason":"%s","message":"%s"}
                """.formatted(
                        history.size(),
                        future.size(),
                        properties.confidenceLevel(),
                        response.durationMs(),
                        jsonEscape(response.reason()),
                        jsonEscape(response.message()))
                .trim();

        ForecastRun run = ForecastRun.accepted(
                scenarioId, 0, "MONTHLY", method, methodVersion, trainingFrom, trainingTo,
                ToolkitVolumeService.hashPoints(assembled), metadata, ownerCcgid, now);
        for (ForecastPointDto dto : response.forecasts()) {
            LocalDate start = dto.dateMonth().withDayOfMonth(1);
            LocalDate end = YearMonth.from(start).atEndOfMonth();
            run.addPoint(ForecastPoint.create(
                    run, start, end, scale(dto.forecast()), scale(dto.lower()), scale(dto.upper())));
        }
        return toView(run);
    }

    /**
     * Builds daily forecast for a DRAFT scenario (not persisted).
     */
    private ForecastView forecastDaily(String ownerCcgid, UUID scenarioId, PreparedForecast prepared) {
        YearMonth forecastMonth = prepared.forecastMonth();
        List<TrainingPoint> assembled = prepared.dailyAssembled();
        List<DailyActual> history = prepared.dailyHistory();
        List<DailyFuture> future = prepared.dailyFuture();

        DailyForecastRequest request = new DailyForecastRequest(
                history, future, properties.confidenceLevel());

        DailyForecastResponse response = forecastClient.forecastDaily(request);

        Instant now = clock.instant();
        String method = response.model() != null && response.model().name() != null
                ? response.model().name() : "SARIMAX";
        String methodVersion = response.model() != null && response.model().version() != null
                ? response.model().version() : "unknown";
        LocalDate trainingFrom = response.model() != null && response.model().trainingStart() != null
                ? response.model().trainingStart() : history.getFirst().date();
        LocalDate trainingTo = response.model() != null && response.model().trainingEnd() != null
                ? response.model().trainingEnd() : history.getLast().date();

        String metadata = """
                {"level":"DAILY","historyDays":%d,"futureDays":%d,"persistMonth":"%s","confidenceLevel":%s,"durationMs":%d,"reason":"%s","message":"%s"}
                """.formatted(
                        history.size(),
                        future.size(),
                        forecastMonth,
                        properties.confidenceLevel(),
                        response.durationMs(),
                        jsonEscape(response.reason()),
                        jsonEscape(response.message()))
                .trim();

        ForecastRun run = ForecastRun.accepted(
                scenarioId, 0, "DAILY", method, methodVersion, trainingFrom, trainingTo,
                ToolkitVolumeService.hashPoints(assembled), metadata, ownerCcgid, now);
        for (DailyForecastPointDto dto : response.forecasts()) {
            if (!YearMonth.from(dto.date()).equals(forecastMonth)) {
                // Bridge days between last Actual and next month are discarded.
                continue;
            }
            run.addPoint(ForecastPoint.create(
                    run, dto.date(), dto.date(),
                    scale(dto.forecast()), scale(dto.lower()), scale(dto.upper())));
        }
        if (run.getPoints().isEmpty()) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "forecast-empty-response",
                    "Daily forecast returned no points for " + forecastMonth + ".");
        }
        return toView(run);
    }

    private ForecastRun toEntity(
            UUID scenarioId, String ownerCcgid, ForecastView view, int runNo, String inputHash) {
        Instant now = clock.instant();
        Instant started = view.startedAt() != null ? view.startedAt() : now;
        ForecastRun run = ForecastRun.accepted(
                scenarioId,
                runNo,
                view.forecastLevel(),
                view.method(),
                view.methodVersion(),
                view.trainingFrom(),
                view.trainingTo(),
                inputHash,
                view.featureMetadata(),
                ownerCcgid,
                started);
        for (ForecastPointView point : view.points()) {
            BigDecimal mean = point.forecastMean() != null ? point.forecastMean() : BigDecimal.ZERO;
            run.addPoint(ForecastPoint.create(
                    run,
                    point.periodStart(),
                    point.periodEnd(),
                    scale(mean),
                    scale(point.lowerBound()),
                    scale(point.upperBound())));
        }
        return run;
    }

    /**
     * Returns the latest ACCEPTED forecast (default MONTHLY).
     */
    @Transactional(readOnly = true)
    public ForecastView getLatestAccepted(String ownerCcgid, UUID exerciseId, UUID scenarioId) {
        return getLatestAccepted(ownerCcgid, exerciseId, scenarioId, "MONTHLY");
    }

    /**
     * Returns the latest ACCEPTED forecast at the given level.
     *
     * @param level MONTHLY or DAILY
     */
    @Transactional(readOnly = true)
    public ForecastView getLatestAccepted(
            String ownerCcgid, UUID exerciseId, UUID scenarioId, String level) {
        exercises.requireReadable(ownerCcgid, exerciseId);
        scenarios.findByIdAndExerciseIdAndDeletedFalse(scenarioId, exerciseId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "scenario-not-found", "The Scenario was not found."));
        String forecastLevel = normalizeLevel(level);
        ForecastRun run = forecastRuns
                .findFirstByScenarioIdAndForecastLevelAndStatusOrderByRunNoDesc(
                        scenarioId, forecastLevel, "ACCEPTED")
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "forecast-not-found",
                        "No ACCEPTED " + forecastLevel + " forecast run exists for this scenario."));
        return toView(run);
    }

    private static ForecastView toView(ForecastRun run) {
        List<ForecastPointView> points = run.getPoints().stream()
                .sorted((a, b) -> a.getPeriodStart().compareTo(b.getPeriodStart()))
                .map(point -> new ForecastPointView(
                        point.getId(),
                        point.getPeriodStart(),
                        point.getPeriodEnd(),
                        point.getForecastMean(),
                        point.getLowerBound(),
                        point.getUpperBound(),
                        point.getAcceptedValue()))
                .toList();
        return new ForecastView(
                run.getId(),
                run.getRunNo(),
                run.getMethod(),
                run.getMethodVersion(),
                run.getStatus(),
                run.getForecastLevel(),
                run.getTrainingFrom(),
                run.getTrainingTo(),
                run.getFeatureMetadata(),
                run.getInputHash(),
                run.getStartedAt(),
                run.getCompletedAt(),
                points,
                metadataText(run.getFeatureMetadata(), "reason"),
                metadataText(run.getFeatureMetadata(), "message"));
    }

    private List<MonthlyActual> buildMonthlyHistory(
            YearMonth sizingMonth,
            List<TrainingPoint> assembled,
            String weekendCode,
            List<LocalDate> nonWorkingHolidays) {
        boolean hasSizing = assembled.stream()
                .anyMatch(point -> YearMonth.from(point.periodStart()).equals(sizingMonth));
        if (!hasSizing) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "forecast-sizing-actual-required",
                    "Enter Actual Volume for " + sizingMonth
                            + " in Associated Data → Volume Input → Monthly. Months before "
                            + sizingMonth + " do not replace the sizing month.");
        }

        List<MonthlyActual> history = new ArrayList<>();
        for (TrainingPoint point : assembled) {
            YearMonth month = YearMonth.from(point.periodStart());
            MonthDayCounts counts = workingDaysCalculator.countMonth(
                    month, weekendCode, nonWorkingHolidays);
            history.add(new MonthlyActual(
                    month.atDay(1),
                    point.actualVolume(),
                    counts.workDays(),
                    counts.weekendDays(),
                    ratioOrZero(point.ratio())));
        }
        if (history.isEmpty()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "forecast-history-empty",
                    "Enter at least one monthly Actual Volume through the sizing month in "
                            + "Associated Data → Volume Input → Monthly before forecast.");
        }
        return history;
    }

    private List<MonthlyFuture> buildMonthlyFuture(
            YearMonth sizingMonth,
            BigDecimal carriedRatio,
            String weekendCode,
            List<LocalDate> nonWorkingHolidays) {
        List<MonthlyFuture> future = new ArrayList<>(FUTURE_MONTHS);
        for (int i = 1; i <= FUTURE_MONTHS; i++) {
            YearMonth month = sizingMonth.plusMonths(i);
            MonthDayCounts counts = workingDaysCalculator.countMonth(
                    month, weekendCode, nonWorkingHolidays);
            future.add(new MonthlyFuture(
                    month.atDay(1), counts.workDays(), counts.weekendDays(), carriedRatio));
        }
        return future;
    }

    private static BigDecimal ratioOrZero(BigDecimal ratio) {
        return ratio == null ? BigDecimal.ZERO : ratio;
    }

    /**
     * History days with Actual (gaps allowed). Last day of sizing month must have Actual.
     */
    private List<DailyActual> buildDailyHistory(
            LocalDate sizingMonth,
            List<TrainingPoint> assembled,
            String weekendCode,
            Map<LocalDate, HolidayDayKind> kinds) {
        LocalDate trainEnd = YearMonth.from(sizingMonth).atEndOfMonth();
        boolean hasEnd = assembled.stream().anyMatch(point -> point.periodStart().equals(trainEnd));
        if (!hasEnd) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "forecast-daily-train-end-actual-required",
                    "Enter Actual Volume for " + trainEnd
                            + " in Associated Data → Volume Input → Daily. That is the last day of sizing month "
                            + YearMonth.from(sizingMonth)
                            + ". Dates in " + YearMonth.from(sizingMonth).plusMonths(1)
                            + " are forecast and cannot be entered.");
        }

        List<DailyActual> history = new ArrayList<>();
        for (TrainingPoint point : assembled) {
            LocalDate day = point.periodStart();
            VolumeDayFlags flags = workingDaysCalculator.volumeDay(day, weekendCode, kinds.get(day));
            history.add(new DailyActual(
                    day,
                    point.actualVolume(),
                    flags.workingDay(),
                    flags.publicHoliday(),
                    ratioOrZero(point.ratio())));
        }
        if (history.isEmpty()) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "forecast-history-empty",
                    "Enter at least one daily Actual Volume through the sizing month in "
                            + "Associated Data → Volume Input → Daily before forecast.");
        }
        return history;
    }

    /**
     * Contiguous future from the day after last history through end of next month.
     * Future days have no Volume Input, so they keep the last history day's adjustment ratio.
     */
    private List<DailyFuture> buildDailyFuture(
            LocalDate lastHistory,
            BigDecimal carriedRatio,
            YearMonth forecastMonth,
            String weekendCode,
            Map<LocalDate, HolidayDayKind> kinds) {
        LocalDate cursor = lastHistory.plusDays(1);
        LocalDate end = forecastMonth.atEndOfMonth();
        if (cursor.isAfter(end)) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "forecast-daily-future-empty",
                    "No daily forecast horizon after " + lastHistory + ".");
        }
        List<DailyFuture> future = new ArrayList<>();
        while (!cursor.isAfter(end)) {
            VolumeDayFlags flags = workingDaysCalculator.volumeDay(
                    cursor, weekendCode, kinds.get(cursor));
            future.add(new DailyFuture(
                    cursor,
                    flags.workingDay(),
                    flags.publicHoliday(),
                    carriedRatio));
            cursor = cursor.plusDays(1);
        }
        return future;
    }

    private CalendarContext loadCalendar(UUID exerciseId) {
        ExerciseTeamSetup setup = teamSetups.findById(exerciseId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "team-setup-required",
                        "Complete Team Setup in Associated Data before forecast."));
        String weekendCode;
        try {
            weekendCode = WeekendCode.storedValue(setup.getWeekendCode());
        } catch (IllegalArgumentException ignored) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "invalid-weekend-code",
                    "Set Weekend code in Associated Data → Team Setup before forecast.");
        }
        Map<LocalDate, HolidayDayKind> kinds = HolidayDays.kinds(holidays
                .findByExerciseIdAndDeletedFalseOrderByHolidayDateAscHolidayNameAsc(exerciseId));
        List<LocalDate> rest = HolidayDays.restDates(kinds);
        return new CalendarContext(weekendCode, rest, kinds);
    }

    private void requireForecastEnabled() {
        if (!properties.enabled()) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "forecast-disabled",
                    "Forecast service integration is disabled");
        }
    }

    private RstExercise requireEditableDraft(String ownerCcgid, UUID exerciseId, UUID scenarioId) {
        RstExercise exercise = exercises.requireOwned(ownerCcgid, exerciseId);
        exercises.requireEditable(exercise);
        Scenario scenario = scenarios.findByIdAndExerciseIdAndDeletedFalse(scenarioId, exerciseId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "scenario-not-found", "The Scenario was not found."));
        if (!scenario.isWorking()) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "scenario-not-editable",
                    "Simulations can only run against a live scenario.");
        }
        return exercise;
    }

    private static String normalizeLevel(String level) {
        if (level == null || level.isBlank()) {
            return "MONTHLY";
        }
        String normalized = level.trim().toUpperCase();
        if (!"MONTHLY".equals(normalized) && !"DAILY".equals(normalized)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "forecast-level-invalid",
                    "forecast level must be MONTHLY or DAILY.");
        }
        return normalized;
    }

    private static BigDecimal scale(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP);
        }
        return value.setScale(6, RoundingMode.HALF_UP);
    }

    private static String jsonEscape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String metadataText(String json, String field) {
        if (json == null || json.isBlank()) {
            return null;
        }
        String needle = "\"" + field + "\":\"";
        int start = json.indexOf(needle);
        if (start < 0) {
            return null;
        }
        int from = start + needle.length();
        StringBuilder value = new StringBuilder();
        for (int i = from; i < json.length(); i++) {
            char current = json.charAt(i);
            if (current == '\\' && i + 1 < json.length()) {
                value.append(json.charAt(i + 1));
                i++;
                continue;
            }
            if (current == '"') {
                break;
            }
            value.append(current);
        }
        return value.toString();
    }

    private record PreparedForecast(
            boolean includeDaily,
            List<TrainingPoint> monthlyAssembled,
            List<TrainingPoint> dailyAssembled,
            List<MonthlyActual> monthlyHistory,
            List<MonthlyFuture> monthlyFuture,
            List<DailyActual> dailyHistory,
            List<DailyFuture> dailyFuture,
            YearMonth forecastMonth) {
    }

    private record CalendarContext(
            String weekendCode,
            List<LocalDate> nonWorkingHolidays,
            Map<LocalDate, HolidayDayKind> kinds) {
    }
}
