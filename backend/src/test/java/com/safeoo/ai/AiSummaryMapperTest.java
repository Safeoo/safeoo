package com.safeoo.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.safeoo.domain.notice.NoticeSummary;
import com.safeoo.domain.notice.NoticeSummary.HazardType;
import com.safeoo.domain.notice.NoticeSummary.Severity;

import tools.jackson.databind.json.JsonMapper;

/** 계약: PROJECT_SPEC §10.4 AI-SUM 출력, {@code prompts/ai-sum_v1.schema.json}. */
class AiSummaryMapperTest {

    private final AiSummaryMapper mapper = new AiSummaryMapper(JsonMapper.builder().build());

    /** ③ v1 평가(docs/ai/eval/2026-12-11_ai-sum_v1_eval40.json)의 실제 응답 */
    static final String VALID = """
            {"summary": "태광푸드의 양념돼지갈비가 알레르기 유발 물질 표시 미표기로 인해 회수된다.", "hazardType": "표시기준",
             "keyIdentifiers": {"productName": "양념돼지갈비", "manufacturer": "태광푸드", "mfgDate": "2025.12.12. ~ 2026.12.09.", "expiry": "제조일로부터 1년"},
             "severityHint": "높음"}""";

    @Test
    @DisplayName("계약에 맞는 응답을 요약으로 바꾼다")
    void valid() {
        NoticeSummary s = mapper.toSummary(VALID);

        assertThat(s.summary()).startsWith("태광푸드의 양념돼지갈비");
        assertThat(s.hazardType()).isEqualTo(HazardType.LABELING);
        assertThat(s.productName()).isEqualTo("양념돼지갈비");
        assertThat(s.mfgDate()).isEqualTo("2025.12.12. ~ 2026.12.09.");
        assertThat(s.severityHint()).isEqualTo(Severity.HIGH);
    }

    @Test
    @DisplayName("위해 유형 6개와 심각도 3개를 모두 받는다")
    void allLabels() {
        for (HazardType t : HazardType.values()) {
            assertThat(mapper.toSummary(VALID.replace("표시기준", t.label())).hazardType()).isEqualTo(t);
        }
        for (Severity v : Severity.values()) {
            assertThat(mapper.toSummary(VALID.replace("높음", v.label())).severityHint()).isEqualTo(v);
        }
    }

    @Test
    @DisplayName("원문이 비어 제품명·업체명이 빈 문자열이면 받고 null로 둔다")
    void emptyIdentifiers() {
        NoticeSummary s = mapper.toSummary(VALID.replace("\"양념돼지갈비\"", "\"\"").replace("\"태광푸드\"", "\"\""));

        assertThat(s.productName()).isNull();
        assertThat(s.manufacturer()).isNull();
    }

    @Test
    @DisplayName("빈 식별자와 null은 null로 둔다")
    void nullIdentifiers() {
        NoticeSummary s = mapper.toSummary(VALID.replace("\"2025.12.12. ~ 2026.12.09.\"", "null").replace("\"제조일로부터 1년\"", "\" \""));

        assertThat(s.mfgDate()).isNull();
        assertThat(s.expiry()).isNull();
    }

    @ParameterizedTest
    @DisplayName("계약과 다른 응답은 거부한다")
    @ValueSource(strings = {
            "",
            "회수 공고입니다",
            "{\"summary\": \"요약\"}",
            "{\"summary\": \"요약\", \"hazardType\": \"알레르기\", \"keyIdentifiers\": {\"productName\": \"a\", \"manufacturer\": \"b\", \"mfgDate\": null, \"expiry\": null}, \"severityHint\": \"높음\"}",
            "{\"summary\": \"요약\", \"hazardType\": \"화학\", \"keyIdentifiers\": {\"productName\": \"a\", \"manufacturer\": \"b\", \"mfgDate\": null, \"expiry\": null}, \"severityHint\": \"매우 높음\"}",
            "{\"summary\": \" \", \"hazardType\": \"화학\", \"keyIdentifiers\": {\"productName\": \"a\", \"manufacturer\": \"b\", \"mfgDate\": null, \"expiry\": null}, \"severityHint\": \"높음\"}",
            "{\"summary\": \"요약\", \"hazardType\": \"화학\", \"keyIdentifiers\": {\"productName\": \"a\", \"manufacturer\": \"b\", \"mfgDate\": null, \"expiry\": null}, \"severityHint\": \"높음\", \"extra\": 1}"})
    void rejectsInvalid(String json) {
        assertThatThrownBy(() -> mapper.toSummary(json)).isInstanceOf(AiResponseException.class);
    }

    @ParameterizedTest
    @DisplayName("제품명·업체명이 없거나 null이면 거부한다")
    @ValueSource(strings = {
            "\"productName\": null, \"manufacturer\": \"b\"",
            "\"productName\": \"a\", \"manufacturer\": null",
            "\"manufacturer\": \"b\"",
            "\"productName\": \"a\""})
    void rejectsMissingIdentifiers(String identifiers) {
        String json = "{\"summary\": \"요약\", \"hazardType\": \"화학\", \"keyIdentifiers\": {" + identifiers
                + ", \"mfgDate\": null, \"expiry\": null}, \"severityHint\": \"높음\"}";

        assertThatThrownBy(() -> mapper.toSummary(json)).isInstanceOf(AiResponseException.class);
    }

    @Test
    @DisplayName("지나치게 긴 요약은 거부한다")
    void rejectsTooLong() {
        String longSummary = "가".repeat(AiSummaryMapper.MAX_SUMMARY_LENGTH + 1);

        assertThatThrownBy(() -> mapper.toSummary(VALID.replaceFirst("태광푸드의 [^\"]*", longSummary)))
                .isInstanceOf(AiResponseException.class);
    }
}
