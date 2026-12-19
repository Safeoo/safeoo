package com.safeoo.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.safeoo.domain.notice.RecallNotice;

/** {@code safeoo.ai.enabled=false}: LLM을 부르지 않는다. 공고는 수동 경로(F06-05)로 처리한다. */
@Component
@ConditionalOnProperty(name = "safeoo.ai.enabled", havingValue = "false")
class DisabledNoticeSummarizer implements NoticeSummarizer {

    @Override
    public SummaryResult summarize(RecallNotice notice) {
        return SummaryResult.disabled();
    }
}
