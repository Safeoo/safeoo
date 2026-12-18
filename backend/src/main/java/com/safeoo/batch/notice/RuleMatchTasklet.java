package com.safeoo.batch.notice;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import com.safeoo.dao.MatchCandidateDao;
import com.safeoo.dao.RecallNoticeDao;
import com.safeoo.dao.RecallNoticeDao.StoredNotice;
import com.safeoo.domain.notice.MatchStatus;
import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.domain.notice.RuleMatch;
import com.safeoo.service.notice.ItemFinder;
import com.safeoo.service.notice.NoticeRuleMatcher;
import com.safeoo.service.notice.i0490.I0490NoticeMapper;

/**
 * ruleMatchStep: {@code UNPROCESSED} 공고를 바코드·품목제조보고번호로 자사 품목과 맞춰 후보를 넣는다(F05-03).
 *
 * <p>대상은 실행할 때 DB 상태로 정한다. 재시작·재실행해도 후보는 (공고, 품목)당 1건이고(UNIQUE), 이미 검토된 후보는
 * 건드리지 않는다. 맞는 품목이 없는 공고는 {@code UNPROCESSED}로 남아 다음 실행에서 다시 본다. 그 사이 품목 마스터가
 * 늘었을 수 있다. AI 후보 매칭(F06-02)이 붙으면 그 Step이 이 공고들을 맡는다.
 */
public class RuleMatchTasklet implements Tasklet {

    private static final Logger log = LoggerFactory.getLogger(RuleMatchTasklet.class);

    private final RecallNoticeDao noticeDao;
    private final MatchCandidateDao candidateDao;
    private final NoticeRuleMatcher matcher;
    private final ItemFinder itemFinder;

    public RuleMatchTasklet(RecallNoticeDao noticeDao, MatchCandidateDao candidateDao, NoticeRuleMatcher matcher,
                            ItemFinder itemFinder) {
        this.noticeDao = noticeDao;
        this.candidateDao = candidateDao;
        this.matcher = matcher;
        this.itemFinder = itemFinder;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        List<StoredNotice> targets = noticeDao.findByMatchStatus(MatchStatus.UNPROCESSED.name());
        int matchedNotices = 0;
        for (StoredNotice stored : targets) {
            RecallNotice notice = I0490NoticeMapper.fromRawJson(stored.rawJson());
            List<RuleMatch> matches = matcher.match(notice, itemFinder);
            if (matches.isEmpty()) {
                continue;
            }
            for (RuleMatch m : matches) {
                candidateDao.insertIfAbsent(stored.noticeId(), m.itemId(), m.method().name(), evidence(m));
            }
            noticeDao.updateMatchStatus(stored.noticeId(), MatchStatus.RULE_MATCHED.name());
            matchedNotices++;
        }
        contribution.incrementWriteCount(matchedNotices);
        log.info("규칙 매칭 대상={} 매칭된 공고={}", targets.size(), matchedNotices);
        return RepeatStatus.FINISHED;
    }

    private static String evidence(RuleMatch m) {
        return switch (m.method()) {
            case RULE_BARCODE -> "바코드 일치: " + m.matchedValue();
            case RULE_REPORT_NO -> "품목제조보고번호 일치: " + m.matchedValue();
            default -> m.matchedValue();
        };
    }
}
