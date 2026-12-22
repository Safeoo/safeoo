package com.safeoo.batch.notice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;

import com.safeoo.ai.MatchResult;
import com.safeoo.ai.MatchResult.AiCandidate;
import com.safeoo.ai.MatchResult.Attempt;
import com.safeoo.dao.AiCallLogDao;
import com.safeoo.dao.AiCallLogDao.NewAiCallLog;
import com.safeoo.dao.ItemDao;
import com.safeoo.dao.MatchCandidateDao;
import com.safeoo.dao.RecallNoticeDao;
import com.safeoo.domain.notice.MatchStatus;

import tools.jackson.databind.json.JsonMapper;

/**
 * 후보 매칭 결과 반영(F06-02). 후보는 {@code PENDING}으로만 넣고(사람이 확정, §7.4), 공고 상태는
 * 후보가 있으면 {@code AI_CANDIDATES}, 없으면 {@code NO_MATCH}. 실패는 {@code AI_FAILED}, 3번째 실패면
 * {@code MANUAL_REQUIRED}. LLM 호출(재요청 포함)마다 {@code ai_call_log}를 남긴다.
 */
public class AiMatchWriter implements ItemWriter<AiMatchOutcome> {

    static final String PURPOSE = "AI_MATCH";
    static final String PROMPT_ID = "ai-match";
    private static final int ERROR_MAX = 500;

    private static final Logger log = LoggerFactory.getLogger(AiMatchWriter.class);

    private final RecallNoticeDao noticeDao;
    private final MatchCandidateDao candidateDao;
    private final ItemDao itemDao;
    private final AiCallLogDao callLogDao;
    private final JsonMapper jsonMapper;
    private final String model;

    public AiMatchWriter(RecallNoticeDao noticeDao, MatchCandidateDao candidateDao, ItemDao itemDao,
                         AiCallLogDao callLogDao, JsonMapper jsonMapper, String model) {
        this.noticeDao = noticeDao;
        this.candidateDao = candidateDao;
        this.itemDao = itemDao;
        this.callLogDao = callLogDao;
        this.jsonMapper = jsonMapper;
        this.model = model;
    }

    @Override
    public void write(Chunk<? extends AiMatchOutcome> chunk) {
        for (AiMatchOutcome outcome : chunk) {
            MatchResult r = outcome.result();
            if (r.status() == MatchResult.Status.DISABLED) {
                continue;
            }
            for (Attempt a : r.attempts()) {
                callLogDao.insert(new NewAiCallLog(PURPOSE, PROMPT_ID, r.promptVersion(), model,
                        AiSummaryWriter.REF_TYPE, outcome.noticeId(), AiLogJson.asJson(jsonMapper, a.requestJson()),
                        AiLogJson.asJson(jsonMapper, a.rawResponse()), a.toolCallsJson(), (int) a.latencyMs(), a.status(),
                        truncate(a.error())));
            }
            if (r.status() == MatchResult.Status.SUCCESS) {
                int saved = 0;
                for (AiCandidate c : r.candidates()) {
                    Long itemId = itemDao.findIdByCode(c.itemCode()).orElse(null);
                    if (itemId != null) {
                        saved += candidateDao.insertAiIfAbsent(outcome.noticeId(), itemId, c.confidence(), c.evidence());
                    }
                }
                MatchStatus status = r.candidates().isEmpty() ? MatchStatus.NO_MATCH : MatchStatus.AI_CANDIDATES;
                noticeDao.updateMatchStatus(outcome.noticeId(), status.name());
                log.info("AI 후보 매칭 notice_id={} 후보={} 상태={}", outcome.noticeId(), saved, status);
            } else {
                if (r.attempts().stream().noneMatch(a -> "FAILED".equals(a.status()))) {
                    // 호출 전에 실패해 기록이 없으면 실패 1건을 남겨 횟수에 들어가게 한다
                    callLogDao.insert(new NewAiCallLog(PURPOSE, PROMPT_ID, r.promptVersion(), model,
                            AiSummaryWriter.REF_TYPE, outcome.noticeId(), null, null, null, 0, "FAILED",
                            truncate(r.error())));
                }
                int failures = callLogDao.countNoticeFailures(PURPOSE, outcome.noticeId());
                MatchStatus status = failures >= MatchStatus.MAX_AI_ATTEMPTS
                        ? MatchStatus.MANUAL_REQUIRED : MatchStatus.AI_FAILED;
                noticeDao.updateMatchStatus(outcome.noticeId(), status.name());
                log.warn("AI 후보 매칭 실패 notice_id={} 실패 {}회 상태={} 사유={}",
                        outcome.noticeId(), failures, status, r.error());
            }
        }
    }

    private static String truncate(String s) {
        return s == null || s.length() <= ERROR_MAX ? s : s.substring(0, ERROR_MAX);
    }
}
