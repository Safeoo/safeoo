package com.safeoo.ai;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.safeoo.ai.MatchResult.AiCandidate;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI-MATCH 응답 검증 (§10.4). 스키마 외에 서버에서만 보는 것: itemCode ∈ Tool 결과(환각 0, F06-02), confidence 0~1,
 * 후보 최대 5개, 근거 필수. 같은 품목이 두 번 오면 처음 것만 쓴다.
 */
final class AiMatchMapper {

    static final int MAX_CANDIDATES = 5;

    private final JsonMapper jsonMapper;

    AiMatchMapper(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper.rebuild().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    record Response(List<Candidate> candidates, String noMatchReason) {
    }

    record Candidate(String itemCode, BigDecimal confidence, String evidence) {
    }

    record Parsed(List<AiCandidate> candidates, String noMatchReason) {
    }

    Parsed toResult(String json, Set<String> toolItemCodes) {
        Response r;
        try {
            r = jsonMapper.readValue(json, Response.class);
        } catch (JacksonException e) {
            throw new AiResponseException("AI 응답이 스키마와 맞지 않습니다: " + e.getOriginalMessage());
        }
        if (r == null || r.candidates() == null) {
            throw new AiResponseException("AI 응답에 candidates가 없습니다");
        }
        if (r.candidates().size() > MAX_CANDIDATES) {
            throw new AiResponseException("후보가 " + MAX_CANDIDATES + "개를 넘습니다: " + r.candidates().size());
        }
        List<AiCandidate> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Candidate c : r.candidates()) {
            if (c == null || c.itemCode() == null || c.itemCode().isBlank()) {
                throw new AiResponseException("itemCode가 비어 있습니다");
            }
            String code = c.itemCode().trim();
            if (!toolItemCodes.contains(code)) {
                throw new AiResponseException("Tool 결과에 없는 itemCode: " + code);
            }
            if (c.confidence() == null || c.confidence().signum() < 0 || c.confidence().compareTo(BigDecimal.ONE) > 0) {
                throw new AiResponseException("confidence가 0~1 범위가 아닙니다: " + code);
            }
            if (c.evidence() == null || c.evidence().isBlank()) {
                throw new AiResponseException("근거가 비어 있습니다: " + code);
            }
            if (seen.add(code)) {
                result.add(new AiCandidate(code, c.confidence(), c.evidence().trim()));
            }
        }
        String reason = r.noMatchReason() == null || r.noMatchReason().isBlank() ? null : r.noMatchReason().trim();
        return new Parsed(List.copyOf(result), result.isEmpty() ? reason : null);
    }
}
