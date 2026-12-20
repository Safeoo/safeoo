package com.safeoo.batch.ingest;

/** 검증에 실패한 행. loadStep이 Skip하고 {@link IngestSkipListener}가 {@code ingest_error}에 남긴다. */
public class RowValidationException extends RuntimeException {

    private final RowError error;

    public RowValidationException(RowError error) {
        super(error.code() + ": " + error.message());
        this.error = error;
    }

    public RowError error() {
        return error;
    }
}
