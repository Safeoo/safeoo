package com.safeoo.ai;

import com.safeoo.domain.notice.NoticeSummary;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * LLM 응답(JSON 문자열) → {@link NoticeSummary}. 응답 검증과 변환은 여기서만 한다(CONVENTIONS §2.4).
 * strict json_schema로 요청하지만 서버에서도 다시 검증한다. 게이트웨이·모델이 바뀌어도 잘못된 값이 저장되지 않게.
 */
final class AiSummaryMapper {

    /** §10.4 "2문장 이내". 문장 수는 세지 않고 지나치게 긴 응답만 막는다 */
    static final int MAX_SUMMARY_LENGTH = 300;

    private final JsonMapper jsonMapper;

    AiSummaryMapper(JsonMapper jsonMapper) {
        // 스키마의 additionalProperties: false와 같게, 모르는 필드가 있으면 거부한다
        this.jsonMapper = jsonMapper.rebuild().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    record Response(String summary, String hazardType, KeyIdentifiers keyIdentifiers, String severityHint) {
    }

    record KeyIdentifiers(String productName, String manufacturer, String mfgDate, String expiry) {
    }

    NoticeSummary toSummary(String json) {
        Response r;
        try {
            r = jsonMapper.readValue(json, Response.class);
        } catch (JacksonException e) {
            throw new AiResponseException("AI 응답이 스키마와 맞지 않습니다: " + e.getOriginalMessage());
        }
        if (r == null || isBlank(r.summary()) || r.keyIdentifiers() == null) {
            throw new AiResponseException("AI 응답에 필수 값이 없습니다");
        }
        // 스키마에서 제품명·업체명은 null을 허용하지 않는 필수 문자열이다. 빈 문자열은 원문이 비어 있는 경우라 허용한다
        if (r.keyIdentifiers().productName() == null || r.keyIdentifiers().manufacturer() == null) {
            throw new AiResponseException("AI 응답에 제품명·업체명이 없습니다");
        }
        if (r.summary().length() > MAX_SUMMARY_LENGTH) {
            throw new AiResponseException("요약이 너무 깁니다: " + r.summary().length() + "자");
        }
        try {
            return new NoticeSummary(
                    r.summary().trim(),
                    NoticeSummary.HazardType.fromLabel(r.hazardType()),
                    nullIfBlank(r.keyIdentifiers().productName()),
                    nullIfBlank(r.keyIdentifiers().manufacturer()),
                    nullIfBlank(r.keyIdentifiers().mfgDate()),
                    nullIfBlank(r.keyIdentifiers().expiry()),
                    NoticeSummary.Severity.fromLabel(r.severityHint()));
        } catch (IllegalArgumentException e) {
            throw new AiResponseException(e.getMessage());
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String nullIfBlank(String s) {
        return isBlank(s) ? null : s.trim();
    }
}
