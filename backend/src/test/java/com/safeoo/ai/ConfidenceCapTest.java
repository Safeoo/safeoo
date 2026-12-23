package com.safeoo.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.safeoo.ai.MatchResult.AiCandidate;

/**
 * 신뢰도 상한: 공고 제조업체가 자사 매입처로 확인되면 상한 없음, 품목 공급사로만 확인되면 0.7, 이름만 비슷하면 0.3.
 * 확인은 Tool 결과(품목 공급사, 매입 이력 공급사)로만 한다.
 */
class ConfidenceCapTest {

    private static final String MAKER = "(주)진푸드";

    @Test
    @DisplayName("공급사도 매입처도 공고 제조업체와 다르면 이름 유사로 보고 0.3으로 낮추고 근거에 이유를 붙인다")
    void apply_nameOnly_cappedTo03() {
        // given: 다른 회사가 만든 들기름, 자사 완제품은 공급사 없음
        List<AiCandidate> candidates = List.of(candidate("P0332", "0.9", "품목명 '들기름 500ml' 일치"));

        // when
        List<AiCandidate> result = ConfidenceCap.apply(candidates, "성림방앗간", suppliers("P0332", null), Map.of());

        // then
        assertThat(result).singleElement().satisfies(c -> {
            assertThat(c.confidence()).isEqualByComparingTo("0.3");
            assertThat(c.evidence()).startsWith("품목명 '들기름 500ml' 일치")
                    .contains("서버 조정", "0.90 → 0.30", "성림방앗간");
        });
    }

    @Test
    @DisplayName("품목 공급사가 공고 제조업체와 같지만 매입 이력으로 확인되지 않으면 0.7까지")
    void apply_supplierOnly_cappedTo07() {
        List<AiCandidate> candidates = List.of(candidate("M0101", "0.95", "공급사 진푸드"));

        List<AiCandidate> result = ConfidenceCap.apply(candidates, MAKER, suppliers("M0101", "진푸드"), Map.of());

        assertThat(result.get(0).confidence()).isEqualByComparingTo("0.7");
        assertThat(result.get(0).evidence()).contains("0.95 → 0.70");
    }

    @Test
    @DisplayName("매입 이력의 공급사가 공고 제조업체와 같으면 모델의 신뢰도와 근거를 그대로 둔다")
    void apply_purchasedFromMaker_unchanged() {
        List<AiCandidate> candidates = List.of(candidate("M0101", "0.95", "진푸드 매입 2026-12-01"));

        List<AiCandidate> result = ConfidenceCap.apply(candidates, MAKER, suppliers("M0101", "가상공급사 S003"),
                Map.of("M0101", Set.of("가상공급사 S003", "주식회사 진푸드")));

        assertThat(result).containsExactlyElementsOf(candidates);
    }

    @Test
    @DisplayName("상한보다 낮은 신뢰도는 바꾸지 않는다")
    void apply_belowCap_unchanged() {
        List<AiCandidate> candidates = List.of(candidate("P0001", "0.2", "이름 일부 일치"));

        List<AiCandidate> result = ConfidenceCap.apply(candidates, "성림방앗간", suppliers("P0001", null), Map.of());

        assertThat(result).containsExactlyElementsOf(candidates);
    }

    @Test
    @DisplayName("공고에 제조업체가 없으면 확인할 수 없으므로 이름 유사로 본다")
    void apply_noMaker_cappedTo03() {
        List<AiCandidate> result = ConfidenceCap.apply(List.of(candidate("M0101", "0.8", "e")), " ",
                suppliers("M0101", "진푸드"), Map.of());

        assertThat(result.get(0).confidence()).isEqualByComparingTo("0.3");
    }

    @Test
    @DisplayName("조정 뒤 신뢰도가 높은 순서로 다시 줄 세운다(같으면 모델이 준 순서)")
    void apply_resortedByCappedConfidence() {
        List<AiCandidate> candidates = List.of(
                candidate("P0001", "0.9", "이름 일치"),
                candidate("M0101", "0.8", "공급사 진푸드"),
                candidate("P0002", "0.3", "이름 일부"));

        List<AiCandidate> result = ConfidenceCap.apply(candidates, MAKER,
                suppliers("P0001", null, "M0101", "진푸드", "P0002", null), Map.of());

        assertThat(result).extracting(AiCandidate::itemCode).containsExactly("M0101", "P0001", "P0002");
    }

    @ParameterizedTest(name = "{0} / {1} → {2}")
    @DisplayName("회사 이름은 법인 표기·띄어쓰기를 빼고, 한쪽이 다른 쪽을 포함하면 같은 회사로 본다")
    @CsvSource({
            "(주)진푸드, 진푸드, true",
            "주식회사 엘케이, ㈜엘케이, true",
            "(주)디앤푸드 여주공장, 디앤푸드, true",
            "농업회사법인 과원주식회사, 과원, true",
            "성림방앗간, 가상공급사 S036, false",
            "(주)A, A식품, false",
            "(주), (주), false"})
    void sameCompany(String a, String b, boolean expected) {
        assertThat(ConfidenceCap.sameCompany(a, b)).isEqualTo(expected);
    }

    private static AiCandidate candidate(String code, String confidence, String evidence) {
        return new AiCandidate(code, new BigDecimal(confidence), evidence);
    }

    /** 공급사가 null인 품목(완제품)이 있어 Map.of 대신 쓴다 */
    private static Map<String, String> suppliers(String... codeAndName) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < codeAndName.length; i += 2) {
            m.put(codeAndName[i], codeAndName[i + 1]);
        }
        return m;
    }
}
