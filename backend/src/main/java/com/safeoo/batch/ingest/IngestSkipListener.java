package com.safeoo.batch.ingest;

import org.springframework.batch.core.listener.SkipListener;

import com.safeoo.dao.IngestErrorDao;
import com.safeoo.dao.IngestErrorDao.NewIngestError;

/** 검증에서 Skip된 행을 {@code ingest_error}에 줄 번호·원문·오류 코드로 남긴다(F02-02). */
public class IngestSkipListener implements SkipListener<TxnRow, ValidTxn> {

    private final IngestErrorDao errorDao;
    private final long fileId;

    public IngestSkipListener(IngestErrorDao errorDao, long fileId) {
        this.errorDao = errorDao;
        this.fileId = fileId;
    }

    @Override
    public void onSkipInProcess(TxnRow row, Throwable t) {
        if (t instanceof RowValidationException e) {
            errorDao.insert(new NewIngestError(fileId, row.lineNo(), row.rawLine(),
                    e.error().code().name(), e.error().message()));
        }
    }
}
