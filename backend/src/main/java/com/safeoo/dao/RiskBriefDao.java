package com.safeoo.dao;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 일일 위험 브리핑(F09-01) 내용 조회. 대상 = 보고 일자 00:00(KST, {@code from}) 이후 처음 수집했거나(신규) 내용이 바뀐(변경)
 * 공고. 끝은 두지 않는다(생성 시각까지): 실패한 날짜를 다음 날 재시작해도 그때 수집한 공고가 그 날짜 브리핑에 들어간다.
 * 후보 검토 상태와 채택 후보의 영향 범위도 읽는다. 조회 SQL → DTO.
 */
@Mapper
public interface RiskBriefDao {

    /**
     * @param isNew 그날 처음 수집한 공고. false면 이전에 수집했고 그날 내용이 바뀐 공고
     * @param summary 요약 성공일 때만
     */
    record BriefNotice(long noticeId, String rtrvldsuseSeq, String productName, String businessName,
                       String gradeName, String reason, LocalDateTime firstSeenAt, boolean isNew, String matchStatus,
                       String aiStatus, String summary, String hazardType, String severityHint, int pendingCount,
                       int acceptedCount, int rejectedCount) {
    }

    /**
     * 채택 후보 1건의 영향 범위(지금 시점 사내 데이터). 수량은 품목 단위다.
     *
     * @param stockLots 잔량이 있는 LOT 수
     * @param productLots 원재료면 이 원재료를 쓴 완제품 LOT 수(정추적 한 단계)
     * @param virtualItem 공고와 연결된 가상 품목(시연용, §7.4)
     */
    record AcceptedImpact(long candidateId, String rtrvldsuseSeq, String noticeProductName, String itemCode,
                          String itemName, String itemType, String unit, boolean virtualItem, int stockLots,
                          int stockSites, BigDecimal stockQty, int deliveries, int customers,
                          BigDecimal deliveredQty, int productLots) {
    }

    List<BriefNotice> findNotices(@Param("from") LocalDateTime from);

    /** 대상 공고의 채택 후보와 {@code from} 이후 채택한 후보 */
    List<AcceptedImpact> findAcceptedImpacts(@Param("from") LocalDateTime from);

    /** 검토 대기 후보가 있는 공고 수(날짜와 무관한 지금 상태, 대시보드 검토 대기 카드와 같은 기준) */
    long countPendingReviewNotices();
}
