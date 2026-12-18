package com.safeoo.ai;

import java.math.BigDecimal;
import java.util.List;

/**
 * AI 후보 매칭 1건의 결과. LLM 호출(재요청 포함)마다 {@link Attempt}를 남겨 {@code ai_call_log}에 기록한다(F06-06).
 *
 * @param candidates 성공일 때만. 모든 itemCode는 그 호출의 Tool 결과에 있던 것이다
 * @param noMatchReason 후보가 없을 때 AI가 쓴 이유
 */
public record MatchResult(Status status, List<AiCandidate> candidates, String noMatchReason, String error,
                          List<Attempt> attempts, String promptVersion) {

    public enum Status { SUCCESS, FAILED, DISABLED }

    public record AiCandidate(String itemCode, BigDecimal confidence, String evidence) {
    }

    /**
     * LLM 호출 1번.
     *
     * @param status {@code SUCCESS}, {@code RETRY}(검증 실패 후 재요청함), {@code FAILED}
     * @param toolCallsJson Tool 호출 내역 JSON
     */
    public record Attempt(String status, String requestJson, String rawResponse, String toolCallsJson,
                          long latencyMs, String error) {
    }

    public MatchResult {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
        attempts = attempts == null ? List.of() : List.copyOf(attempts);
    }

    public static MatchResult success(List<AiCandidate> candidates, String noMatchReason, List<Attempt> attempts,
                                      String promptVersion) {
        return new MatchResult(Status.SUCCESS, candidates, noMatchReason, null, attempts, promptVersion);
    }

    public static MatchResult failed(String error, List<Attempt> attempts, String promptVersion) {
        return new MatchResult(Status.FAILED, List.of(), null, error, attempts, promptVersion);
    }

    public static MatchResult disabled() {
        return new MatchResult(Status.DISABLED, List.of(), null, null, List.of(), null);
    }
}
