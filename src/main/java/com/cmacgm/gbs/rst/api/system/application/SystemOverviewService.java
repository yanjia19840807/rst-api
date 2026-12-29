package com.cmacgm.gbs.rst.api.system.application;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.cmacgm.gbs.rst.api.admin.database.DatabaseRestoreService;
import com.cmacgm.gbs.rst.api.audit.persistence.AuditEventRepository;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * What is running and how much it was used.
 */
@Service
public class SystemOverviewService {

    /** Same span as the default range of the audit log. */
    static final int DAYS = 30;

    /**
     * @param date day in the reader's time zone
     * @param count audit events on that day
     */
    public record DailyCount(LocalDate date, long count) {
    }

    /**
     * @param appVersion version of this build, or null when not built by Maven
     * @param builtAt when it was built
     * @param databaseVersion last applied migration, or null when unknown
     * @param operations one entry per day, oldest first
     */
    public record Overview(
            String appVersion, Instant builtAt, String databaseVersion, List<DailyCount> operations) {
    }

    private final ObjectProvider<BuildProperties> build;
    private final DatabaseRestoreService database;
    private final AuditEventRepository events;
    private final Clock clock;

    /**
     * @param build build information, when present
     * @param database schema version
     * @param events audit events
     * @param clock today
     */
    public SystemOverviewService(
            ObjectProvider<BuildProperties> build,
            DatabaseRestoreService database,
            AuditEventRepository events,
            Clock clock) {
        this.build = build;
        this.database = database;
        this.events = events;
        this.clock = clock;
    }

    /**
     * @param zone reader's time zone, which decides where a day starts
     * @return versions and the daily operation counts
     */
    public Overview overview(String zone) {
        ZoneId zoneId = zoneOf(zone);
        LocalDate today = LocalDate.ofInstant(clock.instant(), zoneId);
        LocalDate first = today.minusDays(DAYS - 1L);
        Map<LocalDate, Long> counted = events.findOccurredAtSince(first.atStartOfDay(zoneId).toInstant()).stream()
                .collect(Collectors.groupingBy(at -> LocalDate.ofInstant(at, zoneId), Collectors.counting()));
        List<DailyCount> operations = new ArrayList<>(DAYS);
        for (LocalDate day = first; !day.isAfter(today); day = day.plusDays(1)) {
            operations.add(new DailyCount(day, counted.getOrDefault(day, 0L)));
        }
        BuildProperties info = build.getIfAvailable();
        return new Overview(
                info == null ? null : info.getVersion(),
                info == null ? null : info.getTime(),
                database.overview().version(),
                operations);
    }

    private static ZoneId zoneOf(String zone) {
        try {
            return ZoneId.of(zone);
        } catch (DateTimeException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "invalid-time-zone", "Unknown time zone.");
        }
    }
}
