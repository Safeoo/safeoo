package com.safeoo.service.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.service.notice.i0490.I0490ApiException;
import com.safeoo.service.notice.i0490.I0490Client;
import com.safeoo.service.notice.i0490.I0490Fixtures;
import com.safeoo.service.notice.i0490.I0490Page;
import com.safeoo.service.notice.i0490.I0490Row;

/** 페이지 루프 규칙: PROJECT_SPEC §8.5 실제 키 확인 결과. */
class NoticeFetcherTest {

    private final List<String> calls = new ArrayList<>();

    private I0490Client pages(I0490Page... responses) {
        return (start, end, changedSince) -> {
            calls.add(start + "/" + end + (changedSince == null ? "" : "/" + changedSince));
            return responses[calls.size() - 1];
        };
    }

    private static I0490Page ok(List<I0490Row> rows, Integer totalCount) {
        return new I0490Page("INFO-000", "정상처리되었습니다.", totalCount, rows);
    }

    @Test
    @DisplayName("받은 행 수가 페이지 크기보다 적으면 total_count와 상관없이 끝낸다")
    void stopsOnShortPage() {
        // total_count 398인데 5행만 온 응답: total_count로 판단하면 다음 페이지를 부르게 된다
        var fetcher = new NoticeFetcher(pages(I0490Fixtures.page("page_ok_sample")), 1000);

        NoticeFetcher.FetchResult result = fetcher.fetch(LocalDate.of(2026, 12, 4));

        assertThat(calls).containsExactly("1/1000/2026-12-04");
        assertThat(result.receivedRows()).isEqualTo(5);
        assertThat(result.notices()).hasSize(5);
        assertThat(result.pages()).isEqualTo(1);
    }

    @Test
    @DisplayName("total_count가 실제보다 1 작아도 마지막 행까지 받는다")
    void doesNotTrustTotalCount() {
        List<I0490Row> rows = I0490Fixtures.rows("page_ok_sample"); // 5행
        // 실제 5행인데 total_count 4: 페이지 크기 4로 두 페이지
        var fetcher = new NoticeFetcher(pages(ok(rows.subList(0, 4), 4), ok(rows.subList(4, 5), 4)), 4);

        NoticeFetcher.FetchResult result = fetcher.fetch(null);

        assertThat(calls).containsExactly("1/4", "5/8");
        assertThat(result.notices()).extracting(RecallNotice::rtrvldsuseSeq).hasSize(5);
    }

    @Test
    @DisplayName("페이지가 꽉 차서 다음 페이지를 불렀는데 INFO-200이면 정상 종료")
    void noDataEndsNormally() {
        var fetcher = new NoticeFetcher(pages(I0490Fixtures.page("page_ok_sample"), I0490Fixtures.page("realkey_info_200_beyond_total")), 5);

        NoticeFetcher.FetchResult result = fetcher.fetch(null);

        assertThat(calls).containsExactly("1/5", "6/10");
        assertThat(result.receivedRows()).isEqualTo(5);
        assertThat(result.pages()).isEqualTo(2);
    }

    @Test
    @DisplayName("첫 페이지부터 INFO-200이면 0건으로 정상 종료")
    void noDataAtAll() {
        var fetcher = new NoticeFetcher(pages(I0490Fixtures.page("info_200_no_data")), 1000);

        assertThat(fetcher.fetch(null).notices()).isEmpty();
    }

    @Test
    @DisplayName("INFO-700(19시 전 당일 조회)은 스케줄 이상이라 Step을 실패시킨다")
    void info700Fails() {
        var fetcher = new NoticeFetcher(pages(I0490Fixtures.page("info_700_today_before_19")), 1000);

        assertThatThrownBy(() -> fetcher.fetch(LocalDate.of(2026, 12, 11)))
                .isInstanceOf(I0490ApiException.class)
                .extracting(e -> ((I0490ApiException) e).resultCode()).isEqualTo("INFO-700");
    }

    @Test
    @DisplayName("ERROR-303(증분 7일 초과)·INFO-100(키 오류)은 Step을 실패시킨다")
    void errorsFail() {
        for (String caseName : new String[] {"error_303_incremental_over_7days", "info_100_invalid_key", "error_302_bad_date_format"}) {
            calls.clear();
            var fetcher = new NoticeFetcher(pages(I0490Fixtures.page(caseName)), 1000);
            assertThatThrownBy(() -> fetcher.fetch(null)).isInstanceOf(I0490ApiException.class);
        }
    }

    @Test
    @DisplayName("같은 공고가 두 페이지에 오면 하나만 남긴다(자연키)")
    void dedupesByNaturalKey() {
        List<I0490Row> rows = I0490Fixtures.rows("page_ok_sample");
        var fetcher = new NoticeFetcher(pages(ok(rows.subList(0, 2), 3), ok(List.of(rows.get(1)), 3)), 2);

        NoticeFetcher.FetchResult result = fetcher.fetch(null);

        assertThat(result.receivedRows()).isEqualTo(3);
        assertThat(result.notices()).extracting(RecallNotice::rtrvldsuseSeq)
                .containsExactly(rows.get(0).rtrvldsuseSeq(), rows.get(1).rtrvldsuseSeq());
    }

    @Test
    @DisplayName("페이지가 끝없이 꽉 차서 오면 무한 루프 대신 실패한다")
    void stopsRunawayLoop() {
        I0490Page full = ok(I0490Fixtures.rows("page_ok_sample").subList(0, 1), 1);
        var fetcher = new NoticeFetcher((start, end, since) -> full, 1);

        assertThatThrownBy(() -> fetcher.fetch(null)).isInstanceOf(I0490ApiException.class);
    }

    @Test
    @DisplayName("페이지 크기는 1~1000 (§8.5 1회 최대 1,000건)")
    void pageSizeLimit() {
        assertThatThrownBy(() -> new NoticeFetcher(pages(), 1001)).isInstanceOf(IllegalArgumentException.class);
    }
}
