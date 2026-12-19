package com.safeoo.domain.ingest;

/**
 * {@code ingest_file.status} (PROJECT_SPEC §7.3).
 * RECEIVED → PROCESSING → COMPLETED | COMPLETED_WITH_ERRORS | FAILED(재시작 시 PROCESSING), 등록 단계 거부는 REJECTED.
 */
public enum IngestFileStatus {
    RECEIVED, PROCESSING, COMPLETED, COMPLETED_WITH_ERRORS, FAILED, REJECTED
}
