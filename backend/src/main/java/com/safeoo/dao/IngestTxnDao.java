package com.safeoo.dao;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 거래 적재 Writer의 SQL (PROJECT_SPEC §10.3). 행마다 객체를 불러오지 않고 chunk 단위 여러 행 SQL로 보낸다.
 * 새 행 판별은 {@code RETURNING}으로만 한다({@code reWriteBatchedInserts}에서는 행별 영향 수를 알 수 없다).
 */
@Mapper
public interface IngestTxnDao {

    record NewLot(int itemId, String lotNo, int originSiteId, LocalDate mfgDate, LocalDate expiryDate) {
    }

    record LotKey(int itemId, String lotNo) {
    }

    record LotId(long lotId, int itemId, String lotNo) {
    }

    record TxnInsert(int siteId, String sourceTxnId, String txnType, long lotId, BigDecimal qtyDelta,
                     String counterpartyType, String counterpartyCode, String refNo, LocalDateTime occurredAt,
                     long fileId, String contentHash) {
    }

    record InsertedTxn(long txnId, int siteId, long lotId, BigDecimal qtyDelta) {
    }

    record BalanceDelta(int siteId, long lotId, BigDecimal qtyDelta, long lastTxnId) {
    }

    record ProductionKey(int siteId, String productionNo) {
    }

    /** 없는 LOT만 만든다. 이미 있으면 그대로 둔다(기존 LOT와의 날짜 비교는 ⑩ LOT_DATE_MISMATCH) */
    void insertLots(@Param("lots") List<NewLot> lots);

    List<LotId> findLotIds(@Param("keys") List<LotKey> keys);

    /** {@code ON CONFLICT (site_id, source_txn_id) DO NOTHING RETURNING}: 새로 들어간 행만 돌려준다 */
    List<InsertedTxn> insertTxns(@Param("txns") List<TxnInsert> txns);

    /** 호출 전에 (site_id, lot_id)별로 합산해야 한다. 한 문장이 같은 행을 두 번 바꾸면 PostgreSQL이 오류를 낸다 */
    void upsertBalances(@Param("deltas") List<BalanceDelta> deltas);

    /** 양쪽 생산 거래가 모인 키만 계보를 생성한다. 이전 청크와 파일의 거래도 함께 집계한다. */
    void refreshGenealogy(@Param("keys") List<ProductionKey> keys);
}
