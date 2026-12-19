package com.safeoo.batch.ingest;

import java.util.List;

/**
 * CSV 데이터 한 줄 (PROJECT_SPEC §8.2 컬럼). 값은 앞뒤 공백을 뺀 원문이고, 빈 칸은 빈 문자열이다.
 *
 * @param lineNo 파일의 줄 번호. 헤더가 1이다
 * @param rawLine {@code ingest_error.raw_line}에 남길 원문
 * @param malformed 컬럼 수가 헤더와 달라 값을 나눌 수 없는 줄
 */
public record TxnRow(
        int lineNo, String rawLine, boolean malformed,
        String txnId, String txnType, String occurredAt, String siteCode, String itemType, String itemCode,
        String lotNo, String qty, String unit, String counterpartyType, String counterpartyCode, String refNo,
        String mfgDate, String expiryDate) {

    /** 헤더 순서 그대로 (§8.2 컬럼) */
    public static final List<String> HEADER = List.of(
            "txn_id", "txn_type", "occurred_at", "site_code", "item_type", "item_code", "lot_no",
            "qty", "unit", "counterparty_type", "counterparty_code", "ref_no", "mfg_date", "expiry_date");

    public static TxnRow malformed(int lineNo, String rawLine) {
        return new TxnRow(lineNo, rawLine, true, "", "", "", "", "", "", "", "", "", "", "", "", "", "");
    }

    /** 대문자로 표준화한 단위 (§8.2: 대소문자 무관) */
    public String normalizedUnit() {
        return unit.toUpperCase();
    }
}
