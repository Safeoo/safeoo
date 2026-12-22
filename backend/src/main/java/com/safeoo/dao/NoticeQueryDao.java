package com.safeoo.dao;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 공고 목록·상세·후보 조회 (F05-02, F06-02 화면, SCR-07). 조회 SQL → DTO.
 *
 * <p>목록 조건과 기준 시각은 대시보드 공고 카드({@code OpsDashboardMapper})와 같게 센다(§9.1, §10.1 카드 건수 = 목록 total).
 */
@Mapper
public interface NoticeQueryDao {

    /**
     * 목록 조건. null이면 그 조건을 쓰지 않는다.
     *
     * @param createdFrom 공고 등록일시({@code cret_dtm}) 시작(포함)
     * @param createdBefore 공고 등록일시 끝(제외). 종료일 다음 날 00:00
     * @param firstSeenFrom 최초 수집 시각 시작(포함, KST)
     * @param firstSeenTo 최초 수집 시각 끝(포함, KST)
     * @param candidateStatus 이 상태의 후보가 하나 이상 있는 공고
     */
    record Filter(String matchStatus, LocalDateTime createdFrom, LocalDateTime createdBefore,
                  LocalDateTime firstSeenFrom, LocalDateTime firstSeenTo, String candidateStatus) {
    }

    record NoticeRow(long noticeId, String rtrvldsuseSeq, String productName, String businessName, String gradeName,
                     LocalDateTime createdAt, LocalDateTime firstSeenAt, LocalDateTime lastChangedAt,
                     String matchStatus, String aiStatus, String hazardType, String severityHint,
                     int candidateCount, int pendingCount) {
    }

    record NoticeDetailRow(long noticeId, String rtrvldsuseSeq, String productName, String reason,
                           String businessName, String barcode, String reportNo, String mfgDateText,
                           String expiryText, String productType, String gradeName, LocalDateTime createdAt,
                           LocalDateTime firstSeenAt, LocalDateTime lastChangedAt, String matchStatus,
                           String aiStatus, Integer aiRetry, String summary, String hazardType, String severityHint,
                           String keyProductName, String keyManufacturer, String keyMfgDate, String keyExpiry,
                           String aiNoMatchReason, String lastAiError) {
    }

    /**
     * @param reviewedBeforeChange 공고 내용이 마지막으로 바뀌기 전에 검토된 후보
     * @param virtualItem 공고와 연결된 가상 품목(시연용, §7.4)
     */
    record CandidateRow(long candidateId, long noticeId, String itemCode, String itemName, String itemType,
                        boolean virtualItem, String method, BigDecimal confidence, String evidence, String status,
                        String reviewedByName, LocalDateTime reviewedAt, String reviewComment,
                        boolean reviewedBeforeChange) {
    }

    long count(@Param("f") Filter filter);

    List<NoticeRow> findPage(@Param("f") Filter filter, @Param("limit") int limit, @Param("offset") long offset);

    Optional<NoticeDetailRow> findDetail(long noticeId);

    boolean exists(long noticeId);

    /** 후보: 대기 우선, 신뢰도 ↓(값 없음은 뒤), 후보 ID ↑ (§10.1) */
    List<CandidateRow> findCandidates(long noticeId);

    Optional<CandidateRow> findCandidate(long candidateId);

    /** 공고 원천 기준 시각: 공고가 마지막으로 수집·변경된 시각과 공고 수집 Job이 마지막으로 끝난 시각 중 늦은 것 */
    LocalDateTime findNoticeDataAsOf();

    /** 검토 대기 기준 시각: 공고 기준 시각과 후보가 마지막으로 검토된 시각 중 늦은 것 (§10.1) */
    LocalDateTime findReviewDataAsOf();
}
