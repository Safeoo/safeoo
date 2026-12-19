package com.safeoo.batch.ingest;

import com.safeoo.domain.ingest.RowErrorCode;

/** 행 오류 하나: 코드와 사람이 읽을 사유 ({@code ingest_error.error_code}, {@code message}) */
public record RowError(RowErrorCode code, String message) {
}
