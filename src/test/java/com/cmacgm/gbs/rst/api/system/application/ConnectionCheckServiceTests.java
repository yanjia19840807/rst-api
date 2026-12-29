package com.cmacgm.gbs.rst.api.system.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import javax.sql.DataSource;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.country.CountryProperties;
import com.cmacgm.gbs.rst.api.forecast.ForecastClient;
import com.cmacgm.gbs.rst.api.forecast.ForecastProperties;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphModels.GraphDriveItem;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphModels.GraphFolder;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphService;
import com.cmacgm.gbs.rst.api.process.ProcessProperties;
import com.cmacgm.gbs.rst.api.system.application.ConnectionCheckService.ConnectionRow;
import com.cmacgm.gbs.rst.api.system.application.ConnectionCheckService.Status;
import com.cmacgm.gbs.rst.api.timesheet.config.TimesheetSharePointProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ConnectionCheckServiceTests {

    private final DataSource dataSource = mock(DataSource.class);
    private final MicrosoftGraphService graph = mock(MicrosoftGraphService.class);
    private final ForecastClient forecastClient = mock(ForecastClient.class);
    private final ProcessProperties process = new ProcessProperties();
    private ConnectionCheckService service;

    @BeforeEach
    void setUp() throws SQLException {
        Connection connection = mock(Connection.class);
        when(connection.createStatement()).thenReturn(mock(Statement.class));
        when(dataSource.getConnection()).thenReturn(connection);
        GraphDriveItem folder = mock(GraphDriveItem.class);
        when(folder.folder()).thenReturn(mock(GraphFolder.class));
        when(folder.isFolder()).thenReturn(true);
        when(graph.getDriveItem(anyString())).thenReturn(folder);
        process.setRemote(true);
        service = service(true, Duration.ofSeconds(5));
    }

    @AfterEach
    void close() {
        service.close();
    }

    @Test
    void reportsEveryConnection() {
        List<ConnectionRow> rows = service.check(false);

        assertThat(rows).extracting(ConnectionRow::id).containsExactly(
                "database", "timesheet-daily", "timesheet-monthly", "gbs-process",
                "customer-country", "country-mapping", "forecast");
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.status()).isEqualTo(Status.AVAILABLE);
            assertThat(row.latencyMs()).isNotNull();
            assertThat(row.message()).isNull();
        });
    }

    @Test
    void oneFailureOnlyAffectsItsOwnRow() {
        doThrow(new ApiException(HttpStatus.BAD_GATEWAY, "graph-request-failed",
                "Graph request failed for get list GBS Process (HTTP 403): denied"))
                .when(graph).requireList(anyString(), org.mockito.ArgumentMatchers.eq("GBS Process"));

        List<ConnectionRow> rows = service.check(false);

        assertThat(row(rows, "gbs-process").status()).isEqualTo(Status.UNAVAILABLE);
        assertThat(row(rows, "gbs-process").message()).isEqualTo("Access was refused (HTTP 403).");
        assertThat(row(rows, "customer-country").status()).isEqualTo(Status.AVAILABLE);
    }

    @Test
    void reportsADatabaseThatCannotBeReached() throws SQLException {
        when(dataSource.getConnection()).thenThrow(new SQLException("Connection refused"));

        ConnectionRow database = row(service.check(false), "database");

        assertThat(database.status()).isEqualTo(Status.UNAVAILABLE);
        assertThat(database.message()).isEqualTo("The database could not be reached.");
    }

    @Test
    void givesUpOnAHangingCheckAndDoesNotStartItTwice() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            release.await();
            return null;
        }).when(forecastClient).checkHealth();
        service.close();
        service = service(true, Duration.ofMillis(200));

        assertThat(row(service.check(false), "forecast").message()).startsWith("No answer within");
        assertThat(row(service.check(true), "forecast").status()).isEqualTo(Status.UNAVAILABLE);

        verify(forecastClient, times(1)).checkHealth();
        release.countDown();
    }

    @Test
    void marksWhatThisEnvironmentDoesNotUse() {
        process.setRemote(false);
        service.close();
        service = service(false, Duration.ofSeconds(5));

        List<ConnectionRow> rows = service.check(false);

        assertThat(row(rows, "gbs-process").status()).isEqualTo(Status.NOT_USED);
        assertThat(row(rows, "forecast").status()).isEqualTo(Status.NOT_USED);
    }

    @Test
    void keepsOutsideAnswersForAWhileButAlwaysAsksTheDatabase() throws SQLException {
        service.check(false);
        service.check(false);

        verify(forecastClient, times(1)).checkHealth();
        verify(dataSource, times(2)).getConnection();

        service.check(true);

        verify(forecastClient, times(2)).checkHealth();
    }

    @Test
    void checksOneConnectionAgainWithoutTouchingTheOthers() throws SQLException {
        service.check(false);

        ConnectionRow forecast = service.checkOne("forecast");

        assertThat(forecast.status()).isEqualTo(Status.AVAILABLE);
        verify(forecastClient, times(2)).checkHealth();
        verify(dataSource, times(1)).getConnection();
        assertThatThrownBy(() -> service.checkOne("nothing"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("no such connection");
    }

    private ConnectionCheckService service(boolean forecastEnabled, Duration timeout) {
        return new ConnectionCheckService(
                dataSource,
                graph,
                new TimesheetSharePointProperties(null, null, null),
                process,
                new CountryProperties(),
                new ForecastProperties("http://localhost:8000", 1000, 1000, forecastEnabled, 0.95, ""),
                forecastClient,
                Clock.fixed(Instant.parse("2026-12-29T06:00:00Z"), ZoneOffset.UTC),
                timeout);
    }

    private static ConnectionRow row(List<ConnectionRow> rows, String id) {
        return rows.stream().filter(item -> item.id().equals(id)).findFirst().orElseThrow();
    }
}
