package com.safeoo.batch.notice;

import org.springframework.batch.infrastructure.item.ItemProcessor;

import com.safeoo.ai.NoticeSummarizer;
import com.safeoo.ai.SummaryResult;
import com.safeoo.dao.RecallNoticeDao;
import com.safeoo.dao.RecallNoticeDao.StoredNotice;
import com.safeoo.service.notice.i0490.I0490NoticeMapper;

/**
 * 공고 ID → LLM 요약. 요약기는 실패를 예외가 아니라 {@code FAILED} 결과로 돌려주므로(RC-21·22·25) 공고 하나의 실패가
 * chunk를 롤백시키지 않는다. 요약기 밖에서 생긴 예상 못 한 예외도 같은 방식으로 실패 결과로 바꾼다.
 */
public class AiSummaryProcessor implements ItemProcessor<Long, AiSummaryOutcome> {

    private final RecallNoticeDao noticeDao;
    private final NoticeSummarizer summarizer;

    public AiSummaryProcessor(RecallNoticeDao noticeDao, NoticeSummarizer summarizer) {
        this.noticeDao = noticeDao;
        this.summarizer = summarizer;
    }

    @Override
    public AiSummaryOutcome process(Long noticeId) {
        StoredNotice stored = noticeDao.findById(noticeId).orElse(null);
        if (stored == null) {
            return null; // 그 사이 지워진 공고는 건너뛴다
        }
        SummaryResult result;
        try {
            result = summarizer.summarize(I0490NoticeMapper.fromRawJson(stored.rawJson()));
        } catch (RuntimeException e) {
            result = SummaryResult.failed("요약 처리 실패: " + e.getClass().getSimpleName(), null, null, null, 0);
        }
        return new AiSummaryOutcome(noticeId, result);
    }
}
