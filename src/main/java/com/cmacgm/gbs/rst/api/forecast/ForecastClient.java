package com.cmacgm.gbs.rst.api.forecast;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.common.logging.RequestId;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.DailyForecastRequest;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.DailyForecastResponse;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.MonthlyForecastRequest;
import com.cmacgm.gbs.rst.api.forecast.ForecastApiModels.MonthlyForecastResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * HTTP client for the Python rst-forecast service (Spring RestClient + Jackson 3).
 */
@Component
public class ForecastClient {

    static final String EXPOSE_ERRORS_HEADER = "X-Rst-Expose-Errors";
    private static final int EXPOSED_ERROR_LIMIT = 8_000;

    private final RestClient restClient;
    private final boolean exposeStacktrace;

    /**
     * Creates the forecast client.
     *
     * @param properties forecast configuration
     * @param jsonMapper Spring Boot Jackson 3 {@link JsonMapper} bean
     * @param exposeStacktrace {@code app.errors.expose-stacktrace}; also asks rst-forecast for its traceback
     */
    public ForecastClient(
            ForecastProperties properties,
            JsonMapper jsonMapper,
            @Value("${app.errors.expose-stacktrace:false}") boolean exposeStacktrace) {
        // HTTP/1.1 is required for uvicorn; JDK HttpClient otherwise prefers HTTP/2.
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(Math.max(1, properties.connectTimeoutMs())))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(Math.max(1, properties.readTimeoutMs())));

        RestClient.Builder builder = RestClient.builder()
                .baseUrl(trimTrailingSlash(properties.baseUrl()))
                .requestFactory(requestFactory)
                .requestInterceptor((request, body, execution) -> {
                    String requestId = RequestId.current();
                    if (requestId != null) {
                        request.getHeaders().set(RequestId.HEADER, requestId);
                    }
                    return execution.execute(request, body);
                })
                .configureMessageConverters(converters -> converters
                        .withJsonConverter(new JacksonJsonHttpMessageConverter(jsonMapper)));
        String apiKey = properties.apiKey();
        if (apiKey != null && !apiKey.isBlank()) {
            builder.defaultHeader("X-API-Key", apiKey.trim());
        }
        if (exposeStacktrace) {
            builder.defaultHeader(EXPOSE_ERRORS_HEADER, "true");
        }
        this.restClient = builder.build();
        this.exposeStacktrace = exposeStacktrace;
    }

    /**
     * Calls GET /health.
     *
     * @throws ApiException when the service does not answer it successfully
     */
    public void checkHealth() {
        try {
            restClient.get().uri("/health").retrieve().toBodilessEntity();
        } catch (RestClientResponseException ex) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "forecast-service-error",
                    "Forecast service answered HTTP " + ex.getStatusCode().value() + ".");
        } catch (RestClientException ex) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "forecast-service-unreachable",
                    "Forecast service could not be reached.");
        }
    }

    /**
     * Calls POST /api/v1/forecasts/monthly.
     *
     * @param request monthly forecast payload
     * @return forecast response
     */
    public MonthlyForecastResponse forecastMonthly(MonthlyForecastRequest request) {
        return postForecast("/api/v1/forecasts/monthly", request, MonthlyForecastResponse.class);
    }

    /**
     * Calls POST /api/v1/forecasts/daily.
     *
     * @param request daily forecast payload
     * @return forecast response
     */
    public DailyForecastResponse forecastDaily(DailyForecastRequest request) {
        return postForecast("/api/v1/forecasts/daily", request, DailyForecastResponse.class);
    }

    private <T> T postForecast(String path, Object request, Class<T> responseType) {
        try {
            T response = restClient.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(responseType);
            if (response == null) {
                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "forecast-empty-response",
                        "Forecast service returned an empty response.");
            }
            if (response instanceof MonthlyForecastResponse monthly
                    && (monthly.forecasts() == null || monthly.forecasts().isEmpty())) {
                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "forecast-empty-response",
                        "Forecast service returned an empty response.");
            }
            if (response instanceof DailyForecastResponse daily
                    && (daily.forecasts() == null || daily.forecasts().isEmpty())) {
                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "forecast-empty-response",
                        "Forecast service returned an empty response.");
            }
            return response;
        } catch (RestClientResponseException ex) {
            throw translate(ex, exposeStacktrace);
        } catch (RestClientException ex) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "forecast-service-unreachable",
                    "Forecast service is unreachable: " + ex.getMessage());
        }
    }

    /**
     * A 422 from rst-forecast is an input error. Its detail is shown as-is.
     * Other responses stay a gateway error. When {@code app.errors.expose-stacktrace}
     * is on, the upstream traceback is a separate {@code trace} property.
     */
    static ApiException translate(RestClientResponseException ex) {
        return translate(ex, false);
    }

    static ApiException translate(RestClientResponseException ex, boolean exposeStacktrace) {
        String body = ex.getResponseBodyAsString();
        String detail = unprocessableDetail(ex.getStatusCode().value(), body);
        if (detail != null) {
            return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "forecast-input-error", detail);
        }
        UpstreamFailure failure = exposeStacktrace ? exposedFailure(body) : new UpstreamFailure(publicError(body), null);
        Map<String, Object> properties = failure.trace() == null ? Map.of() : Map.of("trace", failure.trace());
        return new ApiException(
                HttpStatus.BAD_GATEWAY,
                "forecast-service-error",
                "Forecast service rejected the request: HTTP "
                        + ex.getStatusCode().value()
                        + " "
                        + failure.summary(),
                properties);
    }

    /**
     * Pre and prod keep a short message. A traceback in the body is dropped.
     */
    private static String publicError(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        try {
            JsonNode root = JsonMapper.builder().build().readTree(body);
            if (text(root.get("trace")) != null) {
                String detail = text(root.get("detail"));
                return truncate(detail == null ? "Internal Server Error" : detail);
            }
        } catch (RuntimeException ignored) {
            // Plain text. Fall through.
        }
        return truncate(body);
    }

    /**
     * Short failure text for the response detail. A traceback, when present, stays separate.
     */
    private static UpstreamFailure exposedFailure(String body) {
        if (body == null || body.isBlank()) {
            return new UpstreamFailure("", null);
        }
        try {
            JsonNode root = JsonMapper.builder().build().readTree(body);
            String detail = text(root.get("detail"));
            String trace = text(root.get("trace"));
            if (trace != null) {
                String summary = detail == null ? "Internal Server Error" : detail;
                return new UpstreamFailure(truncate(summary), cap(trace));
            }
            if (detail != null) {
                return new UpstreamFailure(cap(detail), null);
            }
        } catch (RuntimeException ignored) {
            // Not JSON. Show the raw body.
        }
        return new UpstreamFailure(cap(body.trim()), null);
    }

    private record UpstreamFailure(String summary, String trace) {
    }

    private static String text(JsonNode node) {
        if (node == null || !node.isString()) {
            return null;
        }
        String value = node.asString().trim();
        return value.isEmpty() ? null : value;
    }

    private static String cap(String value) {
        return value.length() <= EXPOSED_ERROR_LIMIT
                ? value
                : value.substring(0, EXPOSED_ERROR_LIMIT) + "…";
    }

    private static String unprocessableDetail(int status, String body) {
        if (status != 422 || body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode detail = JsonMapper.builder().build().readTree(body).get("detail");
            if (detail == null || !detail.isString()) {
                return null;
            }
            String text = detail.asString().trim();
            return text.isEmpty() ? null : text;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String trimTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            return "http://localhost:8000";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static String truncate(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String trimmed = body.trim().replace('\n', ' ');
        return trimmed.length() <= 240 ? trimmed : trimmed.substring(0, 240) + "…";
    }
}
