package com.safeoo.dao;

import org.apache.ibatis.annotations.Mapper;

/** {@code ai_call_log}: LLM 호출 기록 (F06-06). API 키는 넣지 않는다. */
@Mapper
public interface AiCallLogDao {

    /** {@code requestJson}·{@code responseJson}은 JSON 문자열이어야 한다(jsonb) */
    record NewAiCallLog(String purpose, String promptId, String promptVersion, String model, String refType,
                        Long refId, String requestJson, String responseJson, Integer latencyMs, String status,
                        String error) {
    }

    int insert(NewAiCallLog log);
}
