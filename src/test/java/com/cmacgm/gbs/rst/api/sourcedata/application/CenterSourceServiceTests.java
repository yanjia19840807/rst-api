package com.cmacgm.gbs.rst.api.sourcedata.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.sourcedata.domain.CenterSource;
import com.cmacgm.gbs.rst.api.sourcedata.persistence.CenterSourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CenterSourceServiceTests {

    @Mock
    private CenterSourceRepository sources;

    private final Map<String, CenterSource> rows = new LinkedHashMap<>();
    private CenterSourceService service;

    @BeforeEach
    void setUp() {
        rows.put("GBS CHINA", CenterSource.create("GBS CHINA", CenterSource.TIMESHEET));
        rows.put("GBS INDIA", CenterSource.create("GBS INDIA", CenterSource.MYHR_SKPI));
        when(sources.findById(any())).thenAnswer(invocation ->
                Optional.ofNullable(rows.get(invocation.getArgument(0))));
        lenient().when(sources.findAll()).thenAnswer(invocation -> new ArrayList<>(rows.values()));
        when(sources.save(any())).thenAnswer(invocation -> {
            CenterSource row = invocation.getArgument(0);
            rows.put(row.getCenter(), row);
            return row;
        });
        service = new CenterSourceService(sources);
    }

    @Test
    void updateKeepsTheCurrentModeUntilTheSwitchIsConfirmed() {
        CenterSource saved = service.update("GBS CHINA", CenterSource.MYHR_SKPI);

        assertThat(saved.getSourceMode()).isEqualTo(CenterSource.TIMESHEET);
        assertThat(saved.getPendingSourceMode()).isEqualTo(CenterSource.MYHR_SKPI);
        assertThat(service.sourceMode("GBS CHINA")).isEqualTo(CenterSource.TIMESHEET);
        assertThat(service.noteKindSynced("GBS CHINA", CenterSource.MYHR_SKPI, true)).isFalse();
        assertThat(saved.getSourceMode()).isEqualTo(CenterSource.TIMESHEET);
        assertThatThrownBy(() -> service.completeSwitch("GBS CHINA"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Both files of the new source must sync first.");
        assertThat(service.noteKindSynced("GBS CHINA", CenterSource.MYHR_SKPI, false)).isTrue();
        assertThat(saved.getSourceMode()).isEqualTo(CenterSource.TIMESHEET);

        service.completeSwitch("GBS CHINA");

        assertThat(saved.getSourceMode()).isEqualTo(CenterSource.MYHR_SKPI);
        assertThat(saved.getPendingSourceMode()).isNull();
    }

    @Test
    void choosingTheCurrentModeCancelsThePendingSwitch() {
        service.update("GBS CHINA", CenterSource.MYHR_SKPI);
        service.noteKindSynced("GBS CHINA", CenterSource.MYHR_SKPI, true);

        CenterSource saved = service.update("GBS CHINA", CenterSource.TIMESHEET);

        assertThat(saved.getSourceMode()).isEqualTo(CenterSource.TIMESHEET);
        assertThat(saved.getPendingSourceMode()).isNull();
        assertThat(service.noteKindSynced("GBS CHINA", CenterSource.MYHR_SKPI, false)).isFalse();
    }

    @Test
    void syncCentersIncludeTheCurrentSourceAndPendingArrivals() {
        service.update("GBS CHINA", CenterSource.MYHR_SKPI);

        assertThat(service.requireSyncCenters(CenterSource.MYHR_SKPI, List.of("GBS INDIA", "GBS CHINA")))
                .containsExactlyInAnyOrder("GBS INDIA", "GBS CHINA");
        assertThatThrownBy(() -> service.requireSyncCenters(CenterSource.TIMESHEET, List.of("GBS INDIA")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.requireSyncCenters(CenterSource.MYHR_SKPI, List.of()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Select at least one center.");
    }

    @Test
    void scheduledCentersStayOnTheCurrentMode() {
        service.update("GBS CHINA", CenterSource.MYHR_SKPI);

        assertThat(service.centersWith(CenterSource.TIMESHEET)).containsExactly("GBS CHINA");
        assertThat(service.pendingCenters(CenterSource.MYHR_SKPI)).containsExactly("GBS CHINA");
        assertThat(service.centersWith(CenterSource.MYHR_SKPI)).containsExactly("GBS INDIA");
    }
}
