package com.cmacgm.gbs.rst.api.exercise.submission.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class ValidationResultDetailJsonTests {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void oldTmsRatioJsonWithoutMissingDatesStillLoads() {
        String json = """
                {"reason":"incomplete-coverage","comparedMonths":0,"mismatches":[],
                 "ratio":null,"tmsVolumeSum":12,"dailyVolumeSum":10,
                 "missingDateCount":3,"threshold":0.80}
                """;
        ValidationResult.Detail detail = mapper.readValue(json, ValidationResult.Detail.class);
        assertThat(detail.reason()).isEqualTo("incomplete-coverage");
        assertThat(detail.missingDateCount()).isEqualTo(3);
        assertThat(detail.missingDates()).isEmpty();
    }

    @Test
    void tmsRatioJsonKeepsMissingDates() {
        ValidationResult.Detail written = ValidationResult.Detail.tmsRatio(
                "monthly-volume-missing",
                null,
                null,
                null,
                2,
                List.of("2026-08-02", "2026-08-03"),
                new BigDecimal("0.80"),
                "monthly-average",
                0);
        ValidationResult.Detail parsed =
                mapper.readValue(mapper.writeValueAsString(written), ValidationResult.Detail.class);
        assertThat(parsed.missingDates()).containsExactly("2026-08-02", "2026-08-03");
        assertThat(parsed.denominatorSource()).isEqualTo("monthly-average");
        assertThat(parsed.monthlyMonthCount()).isEqualTo(0);
    }
}
