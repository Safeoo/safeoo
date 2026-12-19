package com.safeoo.dao;

import org.apache.ibatis.annotations.Mapper;

/** {@code ingest_error}: 행 단위 오류 격리 (F02-02, F02-05). */
@Mapper
public interface IngestErrorDao {

    record NewIngestError(long fileId, int lineNo, String rawLine, String errorCode, String message) {
    }

    void insert(NewIngestError error);

    int countByFile(long fileId);
}
