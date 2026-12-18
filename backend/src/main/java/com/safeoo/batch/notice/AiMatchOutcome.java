package com.safeoo.batch.notice;

import com.safeoo.ai.MatchResult;

/** aiMatchStep에서 공고 1건의 후보 매칭 결과 */
public record AiMatchOutcome(long noticeId, MatchResult result) {
}
