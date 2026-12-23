package com.safeoo.dao;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.safeoo.service.notice.ItemFinder;

/** {@code item} 조회: 공고 규칙 매칭(F05-03)의 정확 일치, AI 후보 매칭 Tool(F06-02)의 이름 검색·매입 이력. */
@Mapper
public interface ItemDao extends ItemFinder {

    record ItemHit(String itemCode, String itemType, String name, String category, String supplierName) {
    }

    record PurchaseRecord(LocalDateTime receivedAt, String siteCode, String lotNo, BigDecimal qty,
                          String supplierCode, String supplierName, LocalDate mfgDate, LocalDate expiryDate) {
    }

    /**
     * 이름 부분 일치 또는 유사도(pg_trgm) 검색. 유사한 순서.
     *
     * @param supplierName null이면 공급사 조건 없음
     */
    List<ItemHit> searchItems(@Param("itemType") String itemType, @Param("keyword") String keyword,
                              @Param("supplierName") String supplierName, @Param("limit") int limit);

    /** 원재료 입고({@code MATERIAL_RECEIPT}) 이력. 최근 순 */
    List<PurchaseRecord> findPurchaseHistory(@Param("itemCode") String itemCode, @Param("limit") int limit);

    Optional<Long> findIdByCode(String itemCode);
}
