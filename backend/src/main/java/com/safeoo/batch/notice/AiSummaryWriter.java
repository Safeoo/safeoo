package com.safeoo.batch.notice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;

import com.safeoo.ai.SummaryResult;
import com.safeoo.dao.AiCallLogDao;
import com.safeoo.dao.AiCallLogDao.NewAiCallLog;
import com.safeoo.dao.RecallNoticeDao;
import com.safeoo.domain.notice.AiSummaryStatus;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 요약 결과를 공고에 반영하고 호출마다 {@code ai_call_log}를 남긴다(F06-01, F06-06).
 * 스키마 검증을 통과한 응답만 {@code ai_summary}에 저장한다. 실패는 횟수를 올리고 3번째면 {@code MANUAL_REQUIRED}(RC-23).
 * AI가 꺼져 있으면({@code DISABLED}) 아무것도 쓰지 않는다(RC-26).
 */
public class AiSummaryWriter implements ItemWriter<AiSummaryOutcome> {

    static final String PURPOSE = "AI_SUM";
    static final String PROMPT_ID = "ai-sum";
    static final String REF_TYPE = "NOTICE";
    private static final int ERROR_MAX = 500;

    private static final Logger log = LoggerFactory.getLogger(AiSummaryWriter.class);

    private final RecallNoticeDao noticeDao;
    private final AiCallLogDao callLogDao;
    private final JsonMapper jsonMapper;
    private final String model;

    public AiSummaryWriter(RecallNoticeDao noticeDao, AiCallLogDao callLogDao, JsonMapper jsonMapper, String model) {
        this.noticeDao = noticeDao;
        this.callLogDao = callLogDao;
        this.jsonMapper = jsonMapper;
        this.model = model;
    }

    @Override
    public void write(Chunk<? extends AiSummaryOutcome> chunk) {
        for (AiSummaryOutcome outcome : chunk) {
            SummaryResult r = outcome.result();
            if (r.status() == SummaryResult.Status.DISABLED) {
                continue;
            }
            callLogDao.insert(new NewAiCallLog(PURPOSE, PROMPT_ID, r.promptVersion(), model, REF_TYPE,
                    outcome.noticeId(), asJson(r.requestJson()), asJson(r.rawResponse()), (int) r.latencyMs(),
                    r.status().name(), truncate(r.error())));
            if (r.status() == SummaryResult.Status.SUCCESS) {
                noticeDao.markSummarySuccess(outcome.noticeId(), r.rawResponse());
            } else {
                String status = noticeDao.markSummaryFailed(outcome.noticeId(), AiSummaryStatus.MAX_ATTEMPTS);
                log.warn("AI 요약 실패 notice_id={} 상태={} 사유={}", outcome.noticeId(), status, r.error());
            }
        }
    }

    /** jsonb 칸에 넣을 값. JSON이 아닌 응답(스키마 위반 등)도 원문을 남기도록 JSON 문자열로 감싼다 */
    String asJson(String text) {
        if (text == null) {
            return null;
        }
        try {
            jsonMapper.readTree(text);
            return text;
        } catch (JacksonException e) {
            return jsonMapper.writeValueAsString(text);
        }
    }

    private static String truncate(String s) {
        return s == null || s.length() <= ERROR_MAX ? s : s.substring(0, ERROR_MAX);
    }
}
