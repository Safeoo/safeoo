package com.safeoo.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.safeoo.domain.notice.RecallNotice;

/** {@code safeoo.ai.enabled=false}: LLM을 부르지 않는다. 후보는 수동 검색(F06-05)으로 넣는다. */
@Component
@ConditionalOnProperty(name = "safeoo.ai.enabled", havingValue = "false")
class DisabledNoticeMatcher implements NoticeMatcher {

    @Override
    public MatchResult match(RecallNotice notice, String summary) {
        return MatchResult.disabled();
    }
}
