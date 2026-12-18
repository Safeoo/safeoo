package com.safeoo.service.notice.i0490;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.safeoo.domain.notice.DateRange;
import com.safeoo.domain.notice.RecallNotice;

/** 기대값은 PROJECT_SPEC §8.5 값 품질과 fixture·실제 응답 원문에서 정했다. */
class I0490NoticeMapperTest {

    @Test
    @DisplayName("빈 문자열 식별자는 식별자 없음으로, 상대 소비기한은 날짜 없음으로 바꾼다")
    void emptyIdentifiersAndRelativeExpiry() {
        RecallNotice n = I0490NoticeMapper.toNotice(I0490Fixtures.row("page_ok_sample", "3000238597"));

        assertThat(n.rtrvldsuseSeq()).isEqualTo("3000238597");
        assertThat(n.productName()).isEqualTo("양념돼지갈비");
        assertThat(n.barcodeText()).isNull();
        assertThat(n.barcodes()).isEmpty();
        assertThat(n.reportNo()).isNull();
        assertThat(n.mfgDateText()).isEqualTo("(제조일자) 2025.12.12. ~ 2026.12.09.");
        assertThat(n.mfgDateRange()).isEqualTo(new DateRange(LocalDate.of(2025, 12, 12), LocalDate.of(2026, 12, 9)));
        assertThat(n.expiryDateText()).isEqualTo("(소비기한) 제조일로부터 1년");
        assertThat(n.expiryDateRange()).isNull();
        assertThat(n.gradeName()).isEqualTo("1등급");
        assertThat(n.createdAt()).isEqualTo(LocalDateTime.of(2026, 12, 11, 17, 21, 34, 447_763_000));
    }

    @Test
    @DisplayName("바코드와 품목제조보고번호가 있는 공고")
    void identifiersPresent() {
        RecallNotice n = I0490NoticeMapper.toNotice(I0490Fixtures.row("page_ok_sample", "3000238495"));

        assertThat(n.barcodes()).containsExactly("8809292031349");
        assertThat(n.reportNo()).isEqualTo("2010001801853");
        assertThat(n.mfgDateRange()).isNull(); // "데이터없음"
        assertThat(n.expiryDateRange()).isEqualTo(new DateRange(LocalDate.of(2027, 5, 21), LocalDate.of(2027, 5, 21)));
    }

    @Test
    @DisplayName("fixture의 모든 행이 변환된다")
    void allFixtureRowsMap() {
        for (String caseName : new String[] {"page_ok_sample", "incremental_chng_dt_sample", "realkey_page_1_5"}) {
            assertThat(I0490Fixtures.rows(caseName))
                    .extracting(I0490NoticeMapper::toNotice)
                    .allSatisfy(n -> {
                        assertThat(n.rtrvldsuseSeq()).isNotBlank();
                        assertThat(n.createdAt()).isNotNull();
                        assertThat(n.contentHash()).hasSize(64);
                    });
        }
    }

    @ParameterizedTest(name = "{0} → {1} ~ {2}")
    @DisplayName("문구 안의 날짜를 찾아 가장 이른 날 ~ 가장 늦은 날로 묶는다")
    @CsvSource(delimiter = '|', value = {
            "(제조일자)2026-03-12~2026-09-22                         | 2026-03-12 | 2026-09-22",
            "(제조일자) 2026-11-18                                   | 2026-11-18 | 2026-11-18",
            "소비기한 2027. 5. 21.                                   | 2027-05-21 | 2027-05-21",
            "(소비기한) 2027-11-18                                   | 2027-11-18 | 2027-11-18",
            "20271130                                                | 2027-11-30 | 2027-11-30",
            "(소비기한) '27.04.01., '27.04.16., '28.06.11.           | 2027-04-01 | 2028-06-11",
            "27.8.25                                                 | 2027-08-25 | 2027-08-25",
            "(소비기한) ①2029.3.10, ②2029.3.11, ③2029.7.1            | 2029-03-10 | 2029-07-01",
            "250g(2026-09-15), 250g(2026-12-15), 500g(2027.04.01.)   | 2026-09-15 | 2027-04-01",
            "제조연월일 2022.11.28, 2022.11.29, 2022.12.20           | 2022-11-28 | 2022-12-20"})
    void parsesDates(String text, LocalDate start, LocalDate end) {
        assertThat(I0490NoticeMapper.dateRange(text)).isEqualTo(new DateRange(start, end));
    }

    @ParameterizedTest
    @DisplayName("날짜로 읽을 수 없는 문구는 날짜 없음이다")
    @ValueSource(strings = {
            "데이터없음", "(소비기한) 제조일로부터 1년", "포장일로부터 36개월까지", "2012.12~2013.04 제조된 제품",
            "(생산년도) 2026년", "24NJT250808(로트번호)", "표시대상 아님", "-", "2026.13.01", " "})
    void unparsableDates(String text) {
        assertThat(I0490NoticeMapper.dateRange(text)).isNull();
    }

    @Test
    @DisplayName("바코드 원문에서 여러 값을 나누고 '미표시' 같은 문구는 뺀다")
    void barcodes() {
        assertThat(I0490NoticeMapper.barcodes("8809003291017, 8809003290911, 8809003291277"))
                .containsExactly("8809003291017", "8809003290911", "8809003291277");
        assertThat(I0490NoticeMapper.barcodes("8809003291000, 8809003291000")).containsExactly("8809003291000");
        assertThat(I0490NoticeMapper.barcodes("R229632780001")).containsExactly("R229632780001");
        assertThat(I0490NoticeMapper.barcodes("미표시 제품")).isEmpty();
        assertThat(I0490NoticeMapper.barcodes("무표시")).isEmpty();
        assertThat(I0490NoticeMapper.barcodes("")).isEmpty();
        assertThat(I0490NoticeMapper.barcodes(null)).isEmpty();
    }

    @Test
    @DisplayName("내용 해시: 같은 원문이면 같고, 필드 하나가 바뀌면 달라진다")
    void contentHash() {
        I0490Row row = I0490Fixtures.row("page_ok_sample", "3000238495");
        I0490Row sameAgain = I0490Fixtures.row("realkey_page_1_5", "3000238495");
        I0490Row reasonChanged = new I0490Row(row.rtrvldsuseSeq(), row.prdtnm(), row.rtrvlprvns() + " (정정)",
                row.bsshnm(), row.addr(), row.telno(), row.brcdno(), row.frmlcunit(), row.mnfdt(),
                row.rtrvlplandocRtrvlmthd(), row.distbtmlmt(), row.prdlstType(), row.imgFilePath(), row.prdlstCd(),
                row.cretDtm(), row.prdlstReportNo(), row.rtrvlGrdcdNm(), row.prdlstCdNm(), row.lcnsNo());

        assertThat(I0490NoticeMapper.contentHash(row)).isEqualTo(I0490NoticeMapper.contentHash(sameAgain));
        assertThat(I0490NoticeMapper.contentHash(row)).isNotEqualTo(I0490NoticeMapper.contentHash(reasonChanged));
        assertThat(I0490NoticeMapper.contentHash(row)).matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("자연키(RTRVLDSUSE_SEQ)가 없는 행은 거부한다")
    void rejectsRowWithoutNaturalKey() {
        I0490Row row = new I0490Row("", "제품", null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null);

        assertThatThrownBy(() -> I0490NoticeMapper.toNotice(row)).isInstanceOf(I0490ApiException.class);
    }
}
