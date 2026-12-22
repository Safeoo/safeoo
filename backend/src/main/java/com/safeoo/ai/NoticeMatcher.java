package com.safeoo.ai;

import com.safeoo.domain.notice.RecallNotice;

/**
 * 공고 AI 후보 매칭 (F06-02). 구현: AI({@link SpringAiNoticeMatcher}), AI 꺼짐({@link DisabledNoticeMatcher}), 테스트 가짜.
 * 실패해도 예외를 던지지 않고 {@link MatchResult#failed}를 돌려준다.
 */
public interface NoticeMatcher {

    /** @param summary 공고 AI 요약문. 요약이 없거나 실패했으면 null */
    MatchResult match(RecallNotice notice, String summary);
}
