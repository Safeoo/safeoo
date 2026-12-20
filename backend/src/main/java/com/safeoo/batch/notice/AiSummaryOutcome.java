package com.safeoo.batch.notice;

import com.safeoo.ai.SummaryResult;

/** aiSummaryStep에서 공고 1건의 요약 결과 */
public record AiSummaryOutcome(long noticeId, SummaryResult result) {
}
