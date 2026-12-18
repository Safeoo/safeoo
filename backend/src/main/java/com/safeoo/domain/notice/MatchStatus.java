package com.safeoo.domain.notice;

/**
 * 공고 매칭 상태 {@code recall_notice.match_status} (PROJECT_SPEC §7.4).
 * 규칙 매칭이 없는 공고는 AI 후보 매칭(F06-02)이 처리할 때까지 {@code UNPROCESSED}로 남는다.
 */
public enum MatchStatus {
    UNPROCESSED,
    RULE_MATCHED,
    AI_CANDIDATES,
    NO_MATCH,
    AI_FAILED,
    MANUAL_REQUIRED
}
