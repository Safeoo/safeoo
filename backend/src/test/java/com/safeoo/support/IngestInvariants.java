package com.safeoo.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 배치 테스트가 끝날 때 확인하는 불변식 (PROJECT_SPEC §12.2 정합성 검증 SQL 중 거래 적재 관련). 결과가 0행이어야 한다.
 * ⑩에서 이동·계보·반품 검사를 더한다.
 */
public final class IngestInvariants {

    /** §12.2 거래의 부모 참조 및 원본 파일 사업장 */
    private static final String TXN_PARENTS = """
            SELECT t.txn_id
            FROM inventory_txn t
            LEFT JOIN site s ON s.site_id = t.site_id
            LEFT JOIN lot l ON l.lot_id = t.lot_id
            LEFT JOIN item i ON i.item_id = l.item_id
            LEFT JOIN ingest_file f ON f.file_id = t.file_id
            WHERE s.site_id IS NULL OR l.lot_id IS NULL OR i.item_id IS NULL
               OR f.file_id IS NULL OR NOT (f.site_id IS NOT DISTINCT FROM t.site_id)
            """;

    /** §12.2 거래 합계와 잔량 양방향 검사 */
    private static final String LEDGER_EQUALS_BALANCE = """
            WITH totals AS (
                SELECT site_id, lot_id, SUM(qty_delta) AS qty
                FROM inventory_txn GROUP BY site_id, lot_id
            )
            SELECT t.site_id, t.lot_id
            FROM totals t LEFT JOIN inventory_balance b USING (site_id, lot_id)
            WHERE b.lot_id IS NULL OR t.qty <> b.qty
            UNION ALL
            SELECT b.site_id, b.lot_id
            FROM inventory_balance b LEFT JOIN totals t USING (site_id, lot_id)
            WHERE t.lot_id IS NULL
            """;

    private static final String NEGATIVE_STOCK = "SELECT site_id, lot_id FROM inventory_balance WHERE qty < 0";

    private final JdbcTemplate jdbc;

    public IngestInvariants(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void assertTxnParentsExist() {
        assertThat(jdbc.queryForList(TXN_PARENTS)).as("거래의 부모 참조·파일 사업장 위반").isEmpty();
    }

    public void assertLedgerEqualsBalance() {
        assertThat(jdbc.queryForList(LEDGER_EQUALS_BALANCE)).as("거래 합계 ≠ 잔량").isEmpty();
    }

    public void assertNoNegativeStock() {
        assertThat(jdbc.queryForList(NEGATIVE_STOCK)).as("음수 재고").isEmpty();
    }

    public void assertAll() {
        assertTxnParentsExist();
        assertLedgerEqualsBalance();
        assertNoNegativeStock();
    }
}
