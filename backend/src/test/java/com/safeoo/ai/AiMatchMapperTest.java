package com.safeoo.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.json.JsonMapper;

/** 계약: PROJECT_SPEC §10.4 AI-MATCH, {@code prompts/ai-match_v1.schema.json} + 서버 검증 */
class AiMatchMapperTest {

    private final AiMatchMapper mapper = new AiMatchMapper(JsonMapper.builder().build());
    private static final Set<String> TOOL_CODES = Set.of("P0001", "M0101");

    @Test
    @DisplayName("Tool 결과에 있는 후보는 받는다. 같은 품목이 두 번 오면 처음 것만")
    void valid() {
        AiMatchMapper.Parsed p = mapper.toResult("""
                {"candidates": [
                  {"itemCode": "P0001", "confidence": 0.9, "evidence": "searchProducts: 양념돼지갈비"},
                  {"itemCode": "M0101", "confidence": 0.4, "evidence": "searchMaterials: 정제염, 공급사 S003"},
                  {"itemCode": "P0001", "confidence": 0.2, "evidence": "중복"}],
                 "noMatchReason": null}""", TOOL_CODES, true);

        assertThat(p.candidates()).extracting(MatchResult.AiCandidate::itemCode).containsExactly("P0001", "M0101");
        assertThat(p.candidates().get(0).confidence()).isEqualByComparingTo(new BigDecimal("0.9"));
        assertThat(p.noMatchReason()).isNull();
    }

    @Test
    @DisplayName("후보가 없으면 이유를 남긴다")
    void noMatch() {
        AiMatchMapper.Parsed p = mapper.toResult(
                "{\"candidates\": [], \"noMatchReason\": \"자사에 비슷한 품목이 없다\"}", TOOL_CODES, true);

        assertThat(p.candidates()).isEmpty();
        assertThat(p.noMatchReason()).isEqualTo("자사에 비슷한 품목이 없다");
    }

    @ParameterizedTest
    @DisplayName("환각 itemCode, 범위 밖 confidence, 빈 근거, 6개 이상, 스키마 위반은 거부한다")
    @ValueSource(strings = {
            "{\"candidates\": [{\"itemCode\": \"P9999\", \"confidence\": 0.9, \"evidence\": \"e\"}], \"noMatchReason\": null}",
            "{\"candidates\": [{\"itemCode\": \"P0001\", \"confidence\": 1.2, \"evidence\": \"e\"}], \"noMatchReason\": null}",
            "{\"candidates\": [{\"itemCode\": \"P0001\", \"confidence\": -0.1, \"evidence\": \"e\"}], \"noMatchReason\": null}",
            "{\"candidates\": [{\"itemCode\": \"P0001\", \"confidence\": 0.5, \"evidence\": \" \"}], \"noMatchReason\": null}",
            "{\"candidates\": [{\"itemCode\": \"\", \"confidence\": 0.5, \"evidence\": \"e\"}], \"noMatchReason\": null}",
            "{\"candidates\": [{\"itemCode\": \"P0001\", \"evidence\": \"e\"}], \"noMatchReason\": null}",
            "{\"candidates\": [{\"itemCode\":\"P0001\",\"confidence\":0.5,\"evidence\":\"e\"},{\"itemCode\":\"P0001\",\"confidence\":0.5,\"evidence\":\"e\"},{\"itemCode\":\"P0001\",\"confidence\":0.5,\"evidence\":\"e\"},{\"itemCode\":\"P0001\",\"confidence\":0.5,\"evidence\":\"e\"},{\"itemCode\":\"P0001\",\"confidence\":0.5,\"evidence\":\"e\"},{\"itemCode\":\"P0001\",\"confidence\":0.5,\"evidence\":\"e\"}], \"noMatchReason\": null}",
            "{\"noMatchReason\": null}",
            "{\"candidates\": [], \"noMatchReason\": null, \"extra\": 1}",
            "후보 없음"})
    void rejectsInvalid(String json) {
        assertThatThrownBy(() -> mapper.toResult(json, TOOL_CODES, true)).isInstanceOf(AiResponseException.class);
    }

    @Test
    @DisplayName("검색 Tool을 부르지 않고 후보 없음으로 답하면 거부한다(NO_MATCH로 확정되지 않게 재요청)")
    void noMatchWithoutSearch_rejected() {
        String json = "{\"candidates\": [], \"noMatchReason\": \"관련 품목 없음\"}";

        assertThatThrownBy(() -> mapper.toResult(json, Set.of(), false))
                .isInstanceOf(AiResponseException.class)
                .hasMessageContaining("searchProducts");
    }

    @Test
    @DisplayName("검색했는데 결과가 없어서 후보 없음이면 받는다")
    void noMatchAfterEmptySearch_accepted() {
        AiMatchMapper.Parsed p = mapper.toResult("{\"candidates\": [], \"noMatchReason\": \"검색 결과 없음\"}",
                Set.of(), true);

        assertThat(p.candidates()).isEmpty();
        assertThat(p.noMatchReason()).isEqualTo("검색 결과 없음");
    }
}
