package com.safeoo.ai;

import com.safeoo.domain.notice.NoticeSummary;

/**
 * AI 요약 1건의 결과. {@code ai_call_log} 기록(F06-06)에 필요한 값도 함께 둔다.
 *
 * @param summary 성공일 때만 값이 있다
 * @param error 실패 사유(키 없는 메시지). 성공이면 null
 * @param rawResponse LLM 응답 원문. 호출 전에 실패했으면 null
 */
public record SummaryResult(
        Status status,
        NoticeSummary summary,
        String error,
        String rawResponse,
        String promptVersion,
        long latencyMs) {

    public enum Status { SUCCESS, FAILED, DISABLED }

    public static SummaryResult success(NoticeSummary summary, String rawResponse, String promptVersion, long latencyMs) {
        return new SummaryResult(Status.SUCCESS, summary, null, rawResponse, promptVersion, latencyMs);
    }

    public static SummaryResult failed(String error, String rawResponse, String promptVersion, long latencyMs) {
        return new SummaryResult(Status.FAILED, null, error, rawResponse, promptVersion, latencyMs);
    }

    public static SummaryResult disabled() {
        return new SummaryResult(Status.DISABLED, null, null, null, null, 0);
    }
}
