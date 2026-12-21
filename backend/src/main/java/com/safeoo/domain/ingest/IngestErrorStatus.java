package com.safeoo.domain.ingest;

/** {@code ingest_error.status}. OPEN: 확인 필요, REPROCESSED: 재처리로 반영됨(F02-06), IGNORED: 무시하기로 함 */
public enum IngestErrorStatus {
    OPEN, REPROCESSED, IGNORED
}
