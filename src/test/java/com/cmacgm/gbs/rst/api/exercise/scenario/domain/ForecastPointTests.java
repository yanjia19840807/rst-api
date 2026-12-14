package com.cmacgm.gbs.rst.api.exercise.scenario.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class ForecastPointTests {

    @Test
    void clampsNegativeForecastMeanToZero() {
        ForecastPoint point = ForecastPoint.create(
                null,
                LocalDate.of(2027, 1, 7),
                LocalDate.of(2027, 1, 7),
                new BigDecimal("-0.000006"),
                new BigDecimal("-0.008974"),
                new BigDecimal("0.008963"));

        assertThat(point.getForecastMean().signum()).isZero();
        assertThat(point.getAcceptedValue().signum()).isZero();
        assertThat(point.getLowerBound()).isEqualByComparingTo("-0.008974");
        assertThat(point.getUpperBound()).isEqualByComparingTo("0.008963");
    }

    @Test
    void keepsPositiveForecastMean() {
        ForecastPoint point = ForecastPoint.create(
                null,
                LocalDate.of(2027, 1, 1),
                LocalDate.of(2027, 1, 31),
                new BigDecimal("50500.000000"),
                new BigDecimal("47728.191658"),
                new BigDecimal("53271.808342"));

        assertThat(point.getForecastMean()).isEqualByComparingTo("50500.000000");
        assertThat(point.getAcceptedValue()).isEqualByComparingTo("50500.000000");
    }
}
