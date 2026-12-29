package com.cmacgm.gbs.rst.api.system.application;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.sql.DataSource;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.logging.RequestId;
import com.cmacgm.gbs.rst.api.country.CountryProperties;
import com.cmacgm.gbs.rst.api.forecast.ForecastClient;
import com.cmacgm.gbs.rst.api.forecast.ForecastProperties;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.cmacgm.gbs.rst.api.process.ProcessProperties;
import com.cmacgm.gbs.rst.api.timesheet.config.TimesheetSharePointProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Says whether the database and the outside services can be reached now. Every check
 * only reads: no file is downloaded and nothing is synced.
 */
@Service
public class ConnectionCheckService {

    private static final Logger log = LoggerFactory.getLogger(ConnectionCheckService.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Duration KEPT = Duration.ofMinutes(1);

    /** Outcome of one check. */
    public enum Status {
        AVAILABLE,
        UNAVAILABLE,
        NOT_USED
    }

    /**
     * @param id stable key
     * @param name label
     * @param status outcome
     * @param checkedAt when it was checked
     * @param latencyMs how long the answer took, or null when nothing was called
     * @param message why it is unavailable or not used
     */
    public record ConnectionRow(
            String id, String name, Status status, Instant checkedAt, Long latencyMs, String message) {
    }

    @FunctionalInterface
    private interface Check {
        void run() throws Exception;
    }

    private record Probe(String id, String name, String notUsed, boolean kept, Check check) {
    }

    private final DataSource dataSource;
    private final MicrosoftGraphService graph;
    private final TimesheetSharePointProperties timesheet;
    private final ProcessProperties process;
    private final CountryProperties country;
    private final ForecastProperties forecast;
    private final ForecastClient forecastClient;
    private final Clock clock;
    private final Duration timeout;
    private final Map<String, CompletableFuture<ConnectionRow>> running = new ConcurrentHashMap<>();
    private final Map<String, ConnectionRow> recent = new ConcurrentHashMap<>();
    // Platform threads: the Graph client blocks inside synchronized blocks.
    private final ExecutorService executor =
            Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("connection-check-", 0).factory());

    @Autowired
    public ConnectionCheckService(
            DataSource dataSource,
            MicrosoftGraphService graph,
            TimesheetSharePointProperties timesheet,
            ProcessProperties process,
            CountryProperties country,
            ForecastProperties forecast,
            ForecastClient forecastClient,
            Clock clock) {
        this(dataSource, graph, timesheet, process, country, forecast, forecastClient, clock, TIMEOUT);
    }

    ConnectionCheckService(
            DataSource dataSource,
            MicrosoftGraphService graph,
            TimesheetSharePointProperties timesheet,
            ProcessProperties process,
            CountryProperties country,
            ForecastProperties forecast,
            ForecastClient forecastClient,
            Clock clock,
            Duration timeout) {
        this.dataSource = dataSource;
        this.graph = graph;
        this.timesheet = timesheet;
        this.process = process;
        this.country = country;
        this.forecast = forecast;
        this.forecastClient = forecastClient;
        this.clock = clock;
        this.timeout = timeout;
    }

    /**
     * Runs the checks side by side. One that fails or hangs only affects its own row.
     *
     * @param again ignore the answers kept from the last minute
     * @return one row per connection
     */
    public List<ConnectionRow> check(boolean again) {
        List<Probe> probes = probes();
        List<CompletableFuture<ConnectionRow>> answers = new ArrayList<>(probes.size());
        for (Probe probe : probes) {
            answers.add(answer(probe, again));
        }
        long deadline = System.nanoTime() + timeout.toNanos();
        List<ConnectionRow> rows = new ArrayList<>(probes.size());
        for (int i = 0; i < probes.size(); i++) {
            rows.add(await(probes.get(i), answers.get(i), deadline));
        }
        return rows;
    }

    /**
     * Checks one connection again, whatever was answered before.
     *
     * @param id connection key
     * @return its row
     */
    public ConnectionRow checkOne(String id) {
        Probe probe = probes().stream()
                .filter(item -> item.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "connection-not-found", "There is no such connection."));
        return await(probe, answer(probe, true), System.nanoTime() + timeout.toNanos());
    }

    @PreDestroy
    void close() {
        executor.shutdownNow();
    }

    private List<Probe> probes() {
        return List.of(
                new Probe("database", "Database", null, false, this::database),
                new Probe("timesheet-daily", "Timesheet Daily", null, true,
                        () -> folder(timesheet.dailyFolder())),
                new Probe("timesheet-monthly", "Timesheet Monthly", null, true,
                        () -> folder(timesheet.monthlyFolder())),
                new Probe("gbs-process", "GBS Process",
                        process.isRemote() ? null : "This environment reads the list from a local file.", true,
                        () -> graph.requireList(
                                process.getSharepoint().getSite(), process.getSharepoint().getList())),
                new Probe("customer-country", "Customer Country", null, true,
                        () -> graph.requireList(
                                country.getSharepoint().getSite(), country.getSharepoint().getList())),
                new Probe("country-mapping", "Country Mapping", null, true,
                        () -> folder(country.getMapping().getFolder())),
                new Probe("forecast", "Forecast service",
                        forecast.enabled() ? null : "Forecasting is turned off in this environment.", true,
                        forecastClient::checkHealth));
    }

    private CompletableFuture<ConnectionRow> answer(Probe probe, boolean again) {
        if (probe.notUsed() != null) {
            return CompletableFuture.completedFuture(new ConnectionRow(
                    probe.id(), probe.name(), Status.NOT_USED, clock.instant(), null, probe.notUsed()));
        }
        ConnectionRow kept = recent.get(probe.id());
        if (probe.kept() && !again && kept != null
                && kept.checkedAt().plus(KEPT).isAfter(clock.instant())) {
            return CompletableFuture.completedFuture(kept);
        }
        return start(probe);
    }

    /** A check that is still hanging is waited for again instead of being started twice. */
    private synchronized CompletableFuture<ConnectionRow> start(Probe probe) {
        CompletableFuture<ConnectionRow> current = running.get(probe.id());
        if (current != null && !current.isDone()) {
            return current;
        }
        CompletableFuture<ConnectionRow> next = new CompletableFuture<>();
        running.put(probe.id(), next);
        executor.execute(RequestId.carry(() -> next.complete(run(probe))));
        return next;
    }

    private ConnectionRow run(Probe probe) {
        long started = System.nanoTime();
        Status status = Status.AVAILABLE;
        String message = null;
        try {
            probe.check().run();
        } catch (Exception ex) {
            log.warn("Connection check failed: {}", probe.id(), ex);
            status = Status.UNAVAILABLE;
            message = FailureText.of(ex);
        }
        ConnectionRow row = new ConnectionRow(
                probe.id(), probe.name(), status, clock.instant(), millisSince(started), message);
        if (probe.kept()) {
            recent.put(probe.id(), row);
        }
        return row;
    }

    private ConnectionRow await(Probe probe, CompletableFuture<ConnectionRow> answer, long deadline) {
        try {
            return answer.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException ex) {
            log.warn("Connection check timed out: {}", probe.id());
            return unavailable(probe, "No answer within " + timeout.toSeconds() + " seconds.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return unavailable(probe, "The check was interrupted.");
        } catch (ExecutionException ex) {
            log.warn("Connection check failed: {}", probe.id(), ex.getCause());
            return unavailable(probe, "The check failed.");
        }
    }

    private ConnectionRow unavailable(Probe probe, String message) {
        return new ConnectionRow(probe.id(), probe.name(), Status.UNAVAILABLE, clock.instant(), null, message);
    }

    private void database() throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.setQueryTimeout((int) Math.max(1, timeout.toSeconds()));
            statement.execute("SELECT 1");
        }
    }

    private void folder(String path) {
        if (!graph.getDriveItem(path).isFolder()) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY, "connection-not-folder", "The SharePoint path is not a folder.");
        }
    }

    private static long millisSince(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }
}
