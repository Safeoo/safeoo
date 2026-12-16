package com.safeoo.service.notice;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.safeoo.domain.notice.MatchMethod;
import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.domain.notice.RuleMatch;

/** 규칙: PROJECT_SPEC §7.4 매칭 우선순위 ① 바코드 ② 품목제조보고번호 (F05-03). */
class NoticeRuleMatcherTest {

    private final NoticeRuleMatcher matcher = new NoticeRuleMatcher();

    /** 품목: 1 = 바코드 A, 2 = 바코드 B, 3 = 보고번호 R, 4 = 바코드 A·보고번호 R */
    private final ItemFinder items = new ItemFinder() {
        private final Map<String, List<Long>> byBarcode = Map.of("8800000000001", List.of(1L, 4L), "8800000000002", List.of(2L));
        private final Map<String, List<Long>> byReportNo = Map.of("2010001801853", List.of(3L, 4L));

        @Override
        public List<Long> findItemIdsByBarcode(String barcode) {
            return byBarcode.getOrDefault(barcode, List.of());
        }

        @Override
        public List<Long> findItemIdsByReportNo(String reportNo) {
            return byReportNo.getOrDefault(reportNo, List.of());
        }
    };

    private static RecallNotice notice(List<String> barcodes, String reportNo) {
        return new RecallNotice("3000000001", "제품", null, null, String.join(", ", barcodes), barcodes, reportNo,
                null, null, null, null, null, null, null, "0".repeat(64));
    }

    @Test
    @DisplayName("바코드로 찾으면 품목제조보고번호는 보지 않는다")
    void barcodeFirst() {
        List<RuleMatch> result = matcher.match(notice(List.of("8800000000001"), "2010001801853"), items);

        assertThat(result).containsExactly(
                new RuleMatch(1L, MatchMethod.RULE_BARCODE, "8800000000001"),
                new RuleMatch(4L, MatchMethod.RULE_BARCODE, "8800000000001"));
    }

    @Test
    @DisplayName("바코드로 못 찾으면 품목제조보고번호로 찾는다")
    void reportNoFallback() {
        List<RuleMatch> result = matcher.match(notice(List.of("8899999999999"), "2010001801853"), items);

        assertThat(result).extracting(RuleMatch::itemId).containsExactly(3L, 4L);
        assertThat(result).extracting(RuleMatch::method).containsOnly(MatchMethod.RULE_REPORT_NO);
    }

    @Test
    @DisplayName("바코드가 여러 개면 모두 찾고, 같은 품목은 한 번만")
    void multipleBarcodes() {
        List<RuleMatch> result = matcher.match(notice(List.of("8800000000002", "8800000000001", "8800000000002"), null), items);

        assertThat(result).extracting(RuleMatch::itemId).containsExactly(2L, 1L, 4L);
    }

    @Test
    @DisplayName("식별자가 없거나 일치하지 않으면 후보 0건(AI 매칭 대상)")
    void noMatch() {
        assertThat(matcher.match(notice(List.of(), null), items)).isEmpty();
        assertThat(matcher.match(notice(List.of("8899999999999"), "1999999999999"), items)).isEmpty();
    }
}
