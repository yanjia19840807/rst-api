package com.cmacgm.gbs.rst.api.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.logging.RequestId;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.MonthlyForecastRequest;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

class ForecastClientTests {

    @Test
    void sendsTheRequestNumberToTheForecastService() throws Exception {
        AtomicReference<String> received = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            received.set(exchange.getRequestHeaders().getFirst("X-Request-ID"));
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        MDC.put(RequestId.MDC_KEY, "abc123");
        try {
            ForecastClient client = new ForecastClient(
                    new ForecastProperties(
                            "http://127.0.0.1:" + server.getAddress().getPort(), 2000, 2000, true, 0.95, ""),
                    JsonMapper.builder().build(),
                    false);

            assertThatThrownBy(() -> client.forecastMonthly(new MonthlyForecastRequest(List.of(), List.of(), 0.95)))
                    .isInstanceOf(ApiException.class);
            assertThat(received.get()).isEqualTo("abc123");
        } finally {
            MDC.remove(RequestId.MDC_KEY);
            server.stop(0);
        }
    }

    @Test
    void passesUnprocessableDetailThrough() {
        ApiException exception = ForecastClient.translate(response(
                422,
                """
                {"type":"forecast-input-error","detail":"14 months of history cannot be fitted. Change the history length and run the forecast again."}
                """));

        assertThat(exception.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(exception.code()).isEqualTo("forecast-input-error");
        assertThat(exception.getMessage()).isEqualTo(
                "14 months of history cannot be fitted. Change the history length and run the forecast again.");
    }

    @Test
    void keepsOtherForecastFailuresAsGatewayErrors() {
        ApiException exception = ForecastClient.translate(response(500, "Internal Server Error"));

        assertThat(exception.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(exception.code()).isEqualTo("forecast-service-error");
        assertThat(exception.getMessage()).contains("HTTP 500");
        assertThat(exception.getMessage()).doesNotContain("Traceback");
    }

    @Test
    void includesUpstreamTraceOnlyWhenExposeEnabled() {
        String body = """
                {"type":"forecast-internal-error","detail":"RuntimeError: secret-bug","trace":"Traceback (most recent call last):\\n  File \\"forecast_service.py\\", line 10, in forecast_monthly\\nRuntimeError: secret-bug"}
                """;

        ApiException hidden = ForecastClient.translate(response(500, body), false);
        ApiException shown = ForecastClient.translate(response(500, body), true);

        assertThat(hidden.getMessage()).contains("RuntimeError: secret-bug");
        assertThat(hidden.getMessage()).doesNotContain("forecast_service.py");
        assertThat(hidden.properties()).doesNotContainKey("trace");
        assertThat(shown.getMessage()).contains("RuntimeError: secret-bug");
        assertThat(shown.getMessage()).doesNotContain("forecast_service.py");
        assertThat(shown.getMessage()).doesNotContain("Traceback");
        assertThat(String.valueOf(shown.properties().get("trace"))).contains("forecast_service.py");
        assertThat(shown.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    private static RestClientResponseException response(int status, String body) {
        return new RestClientResponseException(
                "forecast",
                status,
                "error",
                null,
                body.getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);
    }
}
