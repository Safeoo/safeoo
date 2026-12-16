package com.safeoo.service.notice.i0490;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FixtureI0490ClientTest {

    @Test
    @DisplayName("첫 페이지는 지정한 케이스, 다음 페이지는 데이터 없음(INFO-200)")
    void firstPageThenNoData() {
        var client = new FixtureI0490Client(I0490Fixtures.PATH, "realkey_page_1_5", I0490Fixtures.mapper());

        assertThat(client.fetch(1, 1000, null).rows()).hasSize(5);
        assertThat(client.fetch(1001, 2000, null).isNoData()).isTrue();
    }

    @Test
    @DisplayName("없는 케이스 이름은 시작할 때 바로 알려준다")
    void unknownCase() {
        assertThatThrownBy(() -> new FixtureI0490Client(I0490Fixtures.PATH, "no_such_case", I0490Fixtures.mapper()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("page_ok_sample");
    }
}
