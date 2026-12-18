package com.safeoo.ai;

import com.safeoo.domain.notice.RecallNotice;

/**
 * 공고 AI 요약 (F06-01). 구현: AI({@link SpringAiNoticeSummarizer}), AI 꺼짐({@link DisabledNoticeSummarizer}), 테스트 가짜.
 * 실패해도 예외를 던지지 않고 {@link SummaryResult#failed}를 돌려준다. 공고 하나의 실패가 Step을 멈추지 않게 한다.
 */
public interface NoticeSummarizer {

    SummaryResult summarize(RecallNotice notice);
}
