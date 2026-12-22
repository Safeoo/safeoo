package com.safeoo.service.notice;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.safeoo.dao.NoticeQueryDao;
import com.safeoo.dao.NoticeQueryDao.CandidateRow;
import com.safeoo.dao.NoticeQueryDao.Filter;
import com.safeoo.dao.NoticeQueryDao.NoticeDetailRow;
import com.safeoo.dao.NoticeQueryDao.NoticeRow;
import com.safeoo.domain.notice.MatchMethod;

/**
 * 공고 목록·상세·후보 조회 (F05-02, SCR-07). 시각은 KST 오프셋을 붙여 돌려준다(§10.1).
 *
 * <p>목록의 {@code dataAsOf}는 대시보드 카드와 같은 기준이다. 후보 상태로 거르면 검토 대기 카드처럼 후보 검토 시각까지
 * 반영하고, 아니면 공고 수집 기준 시각을 쓴다(§10.1 "검토 대기 카드와 해당 공고 목록은 같은 기준").
 */
@Service
public class NoticeQueryService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final NoticeQueryDao dao;

    public NoticeQueryService(NoticeQueryDao dao) {
        this.dao = dao;
    }

    public Page<NoticeItem> notices(Filter filter, int page, int size) {
        long total = dao.count(filter);
        List<NoticeItem> content = dao.findPage(filter, size, (long) page * size).stream()
                .map(NoticeQueryService::toItem)
                .toList();
        LocalDateTime asOf = filter.candidateStatus() != null ? dao.findReviewDataAsOf() : dao.findNoticeDataAsOf();
        return new Page<>(content, page, size, total, kst(asOf));
    }

    public Optional<NoticeDetail> notice(long noticeId) {
        return dao.findDetail(noticeId).map(NoticeQueryService::toDetail);
    }

    public Optional<CandidateList> candidates(long noticeId) {
        return dao.findDetail(noticeId).map(notice -> {
            List<Candidate> candidates = dao.findCandidates(noticeId).stream()
                    .map(NoticeQueryService::toCandidate)
                    .toList();
            boolean aiGenerated = candidates.stream().anyMatch(c -> MatchMethod.AI.name().equals(c.method()));
            return new CandidateList(noticeId, notice.matchStatus(), candidates, aiGenerated);
        });
    }

    public Optional<Candidate> candidate(long candidateId) {
        return dao.findCandidate(candidateId).map(NoticeQueryService::toCandidate);
    }

    private static NoticeItem toItem(NoticeRow r) {
        return new NoticeItem(r.noticeId(), r.rtrvldsuseSeq(), r.productName(), r.businessName(), r.gradeName(),
                kst(r.createdAt()), kst(r.firstSeenAt()), kst(r.lastChangedAt()), r.matchStatus(), r.aiStatus(),
                r.hazardType(), r.severityHint(), r.candidateCount(), r.pendingCount());
    }

    private static NoticeDetail toDetail(NoticeDetailRow r) {
        AiSummary summary = r.summary() == null ? null : new AiSummary(r.summary(), r.hazardType(), r.severityHint(),
                new KeyIdentifiers(r.keyProductName(), r.keyManufacturer(), r.keyMfgDate(), r.keyExpiry()));
        return new NoticeDetail(r.noticeId(), r.rtrvldsuseSeq(), r.productName(), r.reason(), r.businessName(),
                r.barcode(), r.reportNo(), r.mfgDateText(), r.expiryText(), r.productType(), r.gradeName(),
                kst(r.createdAt()), kst(r.firstSeenAt()), kst(r.lastChangedAt()), r.matchStatus(), r.aiStatus(),
                r.aiRetry() == null ? 0 : r.aiRetry(), summary, r.aiNoMatchReason(), r.lastAiError());
    }

    private static Candidate toCandidate(CandidateRow r) {
        return new Candidate(r.candidateId(), r.noticeId(),
                new Item(r.itemCode(), r.itemName(), r.itemType(), r.virtualItem()), r.method(), r.confidence(),
                r.evidence(), r.status(), r.reviewedByName(), kst(r.reviewedAt()), r.reviewComment(),
                r.reviewedBeforeChange());
    }

    private static OffsetDateTime kst(LocalDateTime t) {
        return t == null ? null : t.atZone(KST).toOffsetDateTime();
    }

    public record Page<T>(List<T> content, int page, int size, long total, OffsetDateTime dataAsOf) {
    }

    /**
     * 공고 목록 행.
     *
     * @param createdAt 식약처 등록일시
     * @param hazardType AI 요약의 위해 유형(요약 성공일 때만)
     * @param pendingCount 검토 대기 후보 수
     */
    public record NoticeItem(long noticeId, String rtrvldsuseSeq, String productName, String businessName,
                             String gradeName, OffsetDateTime createdAt, OffsetDateTime firstSeenAt,
                             OffsetDateTime lastChangedAt, String matchStatus, String aiStatus, String hazardType,
                             String severityHint, int candidateCount, int pendingCount) {
    }

    /**
     * 공고 상세: 원문 주요 필드, 상태, AI 요약.
     *
     * @param aiSummary 요약에 성공했을 때만. 실패·대기면 null이고 화면은 원문을 보게 한다
     * @param aiNoMatchReason AI 매칭이 후보 없음으로 끝났을 때 AI가 쓴 이유
     * @param lastAiError 공고가 마지막으로 바뀐 뒤 가장 최근의 AI 실패 사유(키·헤더는 기록하지 않는다, F06-06)
     */
    public record NoticeDetail(long noticeId, String rtrvldsuseSeq, String productName, String reason,
                               String businessName, String barcode, String reportNo, String mfgDateText,
                               String expiryText, String productType, String gradeName, OffsetDateTime createdAt,
                               OffsetDateTime firstSeenAt, OffsetDateTime lastChangedAt, String matchStatus,
                               String aiStatus, int aiRetry, AiSummary aiSummary, String aiNoMatchReason,
                               String lastAiError) {
    }

    /** {@code recall_notice.ai_summary} 저장 구조(§10.4)와 같은 모양 */
    public record AiSummary(String summary, String hazardType, String severityHint, KeyIdentifiers keyIdentifiers) {
    }

    public record KeyIdentifiers(String productName, String manufacturer, String mfgDate, String expiry) {
    }

    /** §10.2 응답 예와 같은 모양. {@code aiGenerated}: AI가 만든 후보가 있다 */
    public record CandidateList(long noticeId, String matchStatus, List<Candidate> candidates, boolean aiGenerated) {
    }

    /**
     * @param confidence 규칙·수동 후보는 null
     * @param reviewedBeforeChange 공고 내용이 바뀌기 전에 검토한 후보. 화면에 "공고 변경 전 검토"로 표시한다
     */
    public record Candidate(long candidateId, long noticeId, Item item, String method, BigDecimal confidence,
                            String evidence, String status, String reviewedBy, OffsetDateTime reviewedAt,
                            String reviewComment, boolean reviewedBeforeChange) {
    }

    /** @param virtual 공고와 연결된 가상 품목(시연용 데이터, §7.4) */
    public record Item(String itemCode, String name, String type, boolean virtual) {
    }
}
