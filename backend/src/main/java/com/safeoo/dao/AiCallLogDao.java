package com.safeoo.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** {@code ai_call_log}: LLM 호출 기록 (F06-06). API 키는 넣지 않는다. */
@Mapper
public interface AiCallLogDao {

    /** {@code requestJson}·{@code responseJson}은 JSON 문자열이어야 한다(jsonb) */
    record NewAiCallLog(String purpose, String promptId, String promptVersion, String model, String refType,
                        Long refId, String requestJson, String responseJson, String toolCallsJson,
                        Integer latencyMs, String status, String error) {
    }

    int insert(NewAiCallLog log);

    /**
     * 공고 내용이 마지막으로 바뀐 뒤 그 목적의 호출이 최종 실패({@code FAILED})한 횟수.
     * AI 후보 매칭의 3회 실패 판단에 쓴다(공고에 매칭 실패 횟수 칼럼이 없어서). 재요청({@code RETRY})은 세지 않는다.
     */
    int countNoticeFailures(@Param("purpose") String purpose, @Param("noticeId") long noticeId);
}
