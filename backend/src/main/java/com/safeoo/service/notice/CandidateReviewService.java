package com.safeoo.service.notice;

import java.time.Clock;
import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.safeoo.dao.ItemDao;
import com.safeoo.dao.MatchCandidateDao;
import com.safeoo.dao.NoticeQueryDao;
import com.safeoo.domain.notice.CandidateStatus;
import com.safeoo.domain.notice.CandidateStatus.Decision;
import com.safeoo.service.auth.LoginUser;
import com.safeoo.service.notice.NoticeQueryService.Candidate;

/**
 * 후보 검토(F06-04)와 수동 후보 추가(F06-05). 사람(품질관리 담당자)만 부른다. AI Tool에는 이 기능이 없다(§7.4).
 *
 * <p>상태는 {@link CandidateStatus#transitTo}로만 바꾼다. 후보 행을 잠그고 읽으므로 두 사람이 같은 후보를 동시에
 * 검토하면 뒤 요청은 이미 검토된 상태를 보고 409가 된다.
 */
@Service
public class CandidateReviewService {

    private final MatchCandidateDao candidateDao;
    private final NoticeQueryDao noticeQueryDao;
    private final ItemDao itemDao;
    private final NoticeQueryService queryService;
    private final Clock clock;

    public CandidateReviewService(MatchCandidateDao candidateDao, NoticeQueryDao noticeQueryDao, ItemDao itemDao,
                                  NoticeQueryService queryService, Clock clock) {
        this.candidateDao = candidateDao;
        this.noticeQueryDao = noticeQueryDao;
        this.itemDao = itemDao;
        this.queryService = queryService;
        this.clock = clock;
    }

    /** @throws com.safeoo.domain.InvalidStateTransitionException 이미 검토된 후보 */
    @Transactional
    public Candidate review(long candidateId, Decision decision, String comment, LoginUser reviewer) {
        CandidateStatus current = candidateDao.findStatusForUpdate(candidateId)
                .map(CandidateStatus::valueOf)
                .orElseThrow(() -> new NotFound("후보를 찾을 수 없습니다."));
        CandidateStatus next = current.transitTo(decision.target());
        candidateDao.updateReview(candidateId, next.name(), reviewer.userId(), LocalDateTime.now(clock),
                blankToNull(comment));
        return queryService.candidate(candidateId).orElseThrow();
    }

    /**
     * 수동 검색으로 고른 품목을 {@code PENDING} 후보로 넣는다. AI가 꺼져 있거나 실패한 공고도 이 경로로 회수 등록까지 간다.
     *
     * @throws AlreadyCandidate 이미 그 공고의 후보인 품목
     */
    @Transactional
    public Candidate addManual(long noticeId, String itemCode, LoginUser user) {
        if (!noticeQueryDao.exists(noticeId)) {
            throw new NotFound("공고를 찾을 수 없습니다.");
        }
        long itemId = itemDao.findIdByCode(itemCode.trim())
                .orElseThrow(() -> new UnknownItem("등록되지 않은 품목 코드입니다."));
        long candidateId = candidateDao.insertManual(noticeId, itemId, "담당자 수동 추가(" + user.displayName() + ")")
                .orElseThrow(() -> new AlreadyCandidate("이미 이 공고의 후보에 있는 품목입니다."));
        return queryService.candidate(candidateId).orElseThrow();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public static class NotFound extends RuntimeException {
        NotFound(String message) {
            super(message);
        }
    }

    public static class UnknownItem extends RuntimeException {
        UnknownItem(String message) {
            super(message);
        }
    }

    public static class AlreadyCandidate extends RuntimeException {
        AlreadyCandidate(String message) {
            super(message);
        }
    }
}
