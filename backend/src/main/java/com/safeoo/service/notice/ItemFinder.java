package com.safeoo.service.notice;

import java.util.List;

/**
 * 규칙 매칭용 품목 조회. 구현은 {@code ItemDao}(MyBatis)이고, 테스트는 가짜 구현을 쓴다.
 */
public interface ItemFinder {

    /** {@code item.barcode} 정확 일치 */
    List<Long> findItemIdsByBarcode(String barcode);

    /** {@code item.report_no}(품목제조보고번호) 정확 일치 */
    List<Long> findItemIdsByReportNo(String reportNo);
}
