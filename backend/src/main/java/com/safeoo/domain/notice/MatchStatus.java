package com.safeoo.domain.notice;

/**
 * 공고 매칭 상태 {@code recall_notice.match_status} (PROJECT_SPEC §7.4).
 * 규칙 매칭이 없는 공고는 AI 후보 매칭(F06-02)이 맡는다. 후보가 있으면 {@code AI_CANDIDATES}, 없으면 {@code NO_MATCH}.
 * AI 매칭이 실패하면 {@code AI_FAILED}로 두고 다음 실행에서 다시 시도한다. {@link #MAX_AI_ATTEMPTS}번 실패하면
 * {@code MANUAL_REQUIRED}(수동 검색, F06-05). AI가 꺼져 있으면 {@code UNPROCESSED}로 남는다.
 */
public enum MatchStatus {
    UNPROCESSED,
    RULE_MATCHED,
    AI_CANDIDATES,
    NO_MATCH,
    AI_FAILED,
    MANUAL_REQUIRED;

    public static final int MAX_AI_ATTEMPTS = 3;
}
