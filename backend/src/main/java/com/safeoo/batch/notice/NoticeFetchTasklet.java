package com.safeoo.batch.notice;

import java.time.LocalDate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import com.safeoo.dao.MatchCandidateDao;
import com.safeoo.dao.RecallNoticeDao;
import com.safeoo.dao.RecallNoticeDao.NoticeUpsert;
import com.safeoo.dao.RecallNoticeDao.UpsertedNotice;
import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.service.notice.NoticeFetcher;
import com.safeoo.service.notice.NoticeFetcher.FetchResult;

/**
 * fetchStep: I0490 변경분을 모두 받은 뒤 공고 테이블에 반영한다(F05-01).
 *
 * <p>받기와 반영을 한 Tasklet 트랜잭션으로 묶는다. 받는 도중 실패하면(RC-11·12) DB에 아무것도 쓰지 않았고,
 * 반영 도중 실패하면(RC-14) 전부 롤백된다. 어느 쪽이든 같은 runDate로 재시작하면 처음부터 다시 받는다.
 * 하루 변경분은 많아야 수백 건이라 별도 staging 테이블과 chunk로 나누지 않는다.
 *
 * <p>내용이 바뀐 공고는 매칭·요약 상태가 처음으로 돌아가고(upsert), 이전 내용으로 만든 미검토 규칙·AI 후보를 같은
 * 트랜잭션에서 지운다. 뒤 Step이 다시 매칭한 후보만 최신 공고 기준으로 남는다. 검토된 후보와 수동 후보는 이력으로 둔다.
 */
public class NoticeFetchTasklet implements Tasklet {

    public static final String RECEIVED = "received";
    public static final String INSERTED = "inserted";
    public static final String CHANGED = "changed";
    public static final String STALE_CANDIDATES = "staleCandidates";

    private static final Logger log = LoggerFactory.getLogger(NoticeFetchTasklet.class);

    private final NoticeFetcher fetcher;
    private final RecallNoticeDao noticeDao;
    private final MatchCandidateDao candidateDao;
    private final LocalDate changedSince;

    public NoticeFetchTasklet(NoticeFetcher fetcher, RecallNoticeDao noticeDao, MatchCandidateDao candidateDao,
                              LocalDate changedSince) {
        this.fetcher = fetcher;
        this.noticeDao = noticeDao;
        this.candidateDao = candidateDao;
        this.changedSince = changedSince;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        FetchResult result = fetcher.fetch(changedSince);
        int inserted = 0;
        int changed = 0;
        int staleCandidates = 0;
        for (RecallNotice notice : result.notices()) {
            NoticeUpsert row = NoticeUpsert.of(notice, result.rawJson(notice.rtrvldsuseSeq()));
            UpsertedNotice upserted = noticeDao.upsert(row).orElse(null);
            if (upserted == null) {
                continue;
            }
            if (upserted.inserted()) {
                inserted++;
            } else {
                changed++;
                staleCandidates += candidateDao.deleteStaleMachineCandidates(upserted.noticeId());
            }
        }
        contribution.incrementWriteCount(inserted + changed);

        ExecutionContext ctx = contribution.getStepExecution().getExecutionContext();
        ctx.putInt(RECEIVED, result.receivedRows());
        ctx.putInt(INSERTED, inserted);
        ctx.putInt(CHANGED, changed);
        ctx.putInt(STALE_CANDIDATES, staleCandidates);
        log.info("공고 수집 changedSince={} 받은 행={} 신규={} 변경={} 지운 이전 후보={}", changedSince,
                result.receivedRows(), inserted, changed, staleCandidates);
        return RepeatStatus.FINISHED;
    }
}
