package com.safeoo.domain.notice;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 회수·판매중지 공고 (PROJECT_SPEC §8.3 {@code recall_notice}). I0490 원문은 {@code I0490NoticeMapper}만 다룬다.
 * 문자열 필드의 빈 값은 null이다. 원문 문구(제조일자·소비기한)는 그대로 두고, 읽을 수 있는 날짜만 범위로 따로 둔다.
 *
 * @param rtrvldsuseSeq 자연키(I0490 {@code RTRVLDSUSE_SEQ})
 * @param barcodeText 원문 바코드 문구
 * @param barcodes 규칙 매칭에 쓸 바코드. 원문에서 여러 개를 나누고 "미표시" 같은 문구는 뺀 것
 * @param mfgDateRange 제조일자 범위. 읽을 수 없으면 null(F05-05에서 전체 LOT 후보 제시)
 * @param expiryDateRange 소비기한 범위. 읽을 수 없으면 null
 * @param contentHash 원문 필드 전체의 SHA-256. 같은 공고가 다시 오면 이 값으로 변경 여부를 판단한다(F05-01)
 */
public record RecallNotice(
        String rtrvldsuseSeq,
        String productName,
        String reason,
        String businessName,
        String barcodeText,
        List<String> barcodes,
        String reportNo,
        String mfgDateText,
        DateRange mfgDateRange,
        String expiryDateText,
        DateRange expiryDateRange,
        String productType,
        String gradeName,
        LocalDateTime createdAt,
        String contentHash) {

    public RecallNotice {
        barcodes = List.copyOf(barcodes);
    }
}
