package com.safeoo.batch.notice;

import org.springframework.batch.infrastructure.item.ItemProcessor;

import com.safeoo.ai.MatchResult;
import com.safeoo.ai.NoticeMatcher;
import com.safeoo.dao.RecallNoticeDao;
import com.safeoo.dao.RecallNoticeDao.MatchTarget;
import com.safeoo.service.notice.i0490.I0490NoticeMapper;

/** 공고 ID → AI 후보 매칭. 매칭기는 실패를 결과로 돌려주므로 공고 하나의 실패가 chunk를 롤백시키지 않는다. */
public class AiMatchProcessor implements ItemProcessor<Long, AiMatchOutcome> {

    private final RecallNoticeDao noticeDao;
    private final NoticeMatcher matcher;

    public AiMatchProcessor(RecallNoticeDao noticeDao, NoticeMatcher matcher) {
        this.noticeDao = noticeDao;
        this.matcher = matcher;
    }

    @Override
    public AiMatchOutcome process(Long noticeId) {
        MatchTarget target = noticeDao.findMatchTargetById(noticeId).orElse(null);
        if (target == null) {
            return null;
        }
        MatchResult result;
        try {
            result = matcher.match(I0490NoticeMapper.fromRawJson(target.rawJson()), target.summary());
        } catch (RuntimeException e) {
            result = MatchResult.failed("매칭 처리 실패: " + e.getClass().getSimpleName(), null, null);
        }
        return new AiMatchOutcome(noticeId, result);
    }
}
