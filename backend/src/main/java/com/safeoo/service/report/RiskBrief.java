package com.safeoo.service.report;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import com.safeoo.dao.RiskBriefDao.AcceptedImpact;
import com.safeoo.dao.RiskBriefDao.BriefNotice;
import com.safeoo.service.inventory.FreshnessService.SiteFreshness;

/**
 * 일일 위험 브리핑 1부의 내용 (F09-01). PDF 템플릿({@code pdf.RiskBriefHtml})이 이 값만 읽는다.
 *
 * @param reportDate 보고 대상 일자(= recallNoticeJob의 runDate)
 * @param generatedAt 만든 시각(KST)
 * @param notices 그날 처음 수집했거나 내용이 바뀐 공고
 * @param pendingReviewNotices 지금 검토 대기 후보가 있는 공고 수(날짜와 무관)
 * @param impacts 채택 후보의 영향 범위
 * @param sites 사업장별 데이터 최신성(F03-06)
 * @param aiEnabled AI 기능이 켜져 있었는가. 꺼져 있으면 요약이 없는 것이 정상이다
 */
public record RiskBrief(LocalDate reportDate, LocalDateTime generatedAt, List<BriefNotice> notices,
                        long pendingReviewNotices, List<AcceptedImpact> impacts, List<SiteFreshness> sites,
                        boolean aiEnabled) {

    public RiskBrief {
        notices = List.copyOf(notices);
        impacts = List.copyOf(impacts);
        sites = List.copyOf(sites);
    }

    public long newCount() {
        return notices.stream().filter(BriefNotice::isNew).count();
    }

    public long changedCount() {
        return notices.size() - newCount();
    }

    /** 요약에 실패한 공고 수(AI_FAILED·MANUAL_REQUIRED) */
    public long summaryFailedCount() {
        return notices.stream().filter(n -> n.aiStatus() != null && !"SUCCESS".equals(n.aiStatus())).count();
    }

    public long pendingCandidates() {
        return notices.stream().mapToLong(BriefNotice::pendingCount).sum();
    }
}
