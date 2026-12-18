package com.safeoo.domain.notice;

/**
 * 공고 AI 요약 상태 {@code recall_notice.ai_status} (F06-01, PROJECT_SPEC §7.4).
 * 아직 요약하지 않은 공고는 null이다. 실패하면 {@code AI_FAILED}로 두고 다음 실행에서 다시 요약한다.
 * {@link #MAX_ATTEMPTS}번 실패하면 {@code MANUAL_REQUIRED}가 되어 더는 LLM을 부르지 않는다.
 */
public enum AiSummaryStatus {
    SUCCESS,
    AI_FAILED,
    MANUAL_REQUIRED;

    public static final int MAX_ATTEMPTS = 3;
}
