package com.cmacgm.gbs.rst.api.common.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.cmacgm.gbs.rst.api.common.error.ApiException;

import org.junit.jupiter.api.Test;

class ListSortTest {

    private static final Set<String> FIELDS = Set.of("name", "amount");
    private static final Set<String> TEXT = Set.of("name");
    private static final Map<String, Function<Row, ?>> KEYS = Map.of(
            "name", Row::name,
            "amount", Row::amount);

    @Test
    void keepsTheExistingOrderWhenSortIsOmitted() {
        List<Row> rows = List.of(new Row("b", 2), new Row("a", 1));

        assertThat(ListSort.order(rows, null, null, FIELDS, TEXT, KEYS)).containsExactlyElementsOf(rows);
    }

    @Test
    void sortsTextAscendingAndPutsBlanksLast() {
        List<Row> rows = List.of(new Row("b", 1), new Row(null, 2), new Row("A", 3));

        assertThat(ListSort.order(rows, "name", null, FIELDS, TEXT, KEYS))
                .extracting(Row::name)
                .containsExactly("A", "b", null);
    }

    @Test
    void sortsAmountsDescending() {
        List<Row> rows = List.of(new Row("a", 1), new Row("b", null), new Row("c", 9));

        assertThat(ListSort.order(rows, "amount", "desc", FIELDS, TEXT, KEYS))
                .extracting(Row::amount)
                .containsExactly(9, 1, null);
    }

    @Test
    void rejectsAnUnknownColumn() {
        assertThatThrownBy(() -> ListSort.order(List.of(), "remarks", "asc", FIELDS, TEXT, KEYS))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("remarks");
    }

    private record Row(String name, Integer amount) {
    }
}
