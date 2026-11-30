package com.cmacgm.gbs.rst.api.timesheet.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cmacgm.gbs.rst.api.common.error.ApiException;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

class SourceSnapshotListSortTest {

    @Test
    void keepsNewestStartedAtFirstWhenSortIsOmitted() {
        Sort.Order order = SourceSnapshotListSort.toSort(null, null).getOrderFor("startedAt");

        assertThat(order).isNotNull();
        assertThat(order.isDescending()).isTrue();
        assertThat(order.getNullHandling()).isEqualTo(Sort.NullHandling.NULLS_LAST);
    }

    @Test
    void sortsTextAscendingAndTimesDescendingOnTheFirstClick() {
        Sort.Order kind = SourceSnapshotListSort.toSort("kind", null).getOrderFor("kind");
        Sort.Order started = SourceSnapshotListSort.toSort("startedAt", null).getOrderFor("startedAt");

        assertThat(kind).isNotNull();
        assertThat(kind.isAscending()).isTrue();
        assertThat(kind.isIgnoreCase()).isTrue();
        assertThat(started).isNotNull();
        assertThat(started.isDescending()).isTrue();
    }

    @Test
    void rejectsAnUnknownColumn() {
        assertThatThrownBy(() -> SourceSnapshotListSort.toSort("createdBy", "asc"))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).code())
                .isEqualTo("invalid-list-sort");
    }
}
