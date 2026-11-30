package com.cmacgm.gbs.rst.api.tms.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cmacgm.gbs.rst.api.common.error.ApiException;

import org.junit.jupiter.api.Test;

class TmsSessionSortTest {

    @Test
    void defaultsToNewestStartWhenSortIsOmitted() {
        TmsSessionSort sort = TmsSessionSort.parse(null, null);

        assertThat(sort).isEqualTo(TmsSessionSort.DEFAULT);
        assertThat(sort.field()).isEqualTo("startedAt");
        assertThat(sort.ascending()).isFalse();
    }

    @Test
    void startsTextAscendingAndAmountsDescending() {
        assertThat(TmsSessionSort.parse("toolkitName", null).ascending()).isTrue();
        assertThat(TmsSessionSort.parse("duration", null).ascending()).isFalse();
        assertThat(TmsSessionSort.parse("reference", "desc").ascending()).isFalse();
    }

    @Test
    void rejectsUnknownFields() {
        assertThatThrownBy(() -> TmsSessionSort.parse("remarks", "asc"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("remarks");
    }
}
