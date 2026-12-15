package com.safeoo.service.notice;

import java.util.List;

/**
 * 규칙 매칭용 품목 조회. ⑥ DDL 확정 후 {@code item} MyBatis 매퍼가 이 인터페이스를 확장해 구현한다.
 */
public interface ItemFinder {

    /** {@code item.barcode} 정확 일치 */
    List<Long> findItemIdsByBarcode(String barcode);

    /** {@code item.report_no}(품목제조보고번호) 정확 일치 */
    List<Long> findItemIdsByReportNo(String reportNo);
}
