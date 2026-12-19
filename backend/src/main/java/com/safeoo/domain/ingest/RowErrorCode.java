package com.safeoo.domain.ingest;

/**
 * 행 단위 오류 코드 (PROJECT_SPEC §8.2 오류 코드 표의 "행"). 오류 행은 {@code ingest_error}에 격리하고 재고에 반영하지 않는다.
 * 한 행에 오류가 여럿이면 처음 판정된 코드 하나만 기록한다.
 */
public enum RowErrorCode {
    MISSING_FIELD,
    INVALID_FORMAT,
    UNSUPPORTED_TYPE,
    SITE_MISMATCH,
    INVALID_SITE_FOR_TYPE,
    UNKNOWN_CODE,
    ITEM_TYPE_MISMATCH,
    INVALID_QTY,
    UNIT_MISMATCH,
    LOT_DATE_MISMATCH,
    TXN_CONFLICT,
    NEGATIVE_STOCK
}
