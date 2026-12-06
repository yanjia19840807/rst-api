package com.cmacgm.gbs.rst.api.forecast;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;

class ForecastClientTests {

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
