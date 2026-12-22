package com.safeoo.dao;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** {@code ingest_error}: 행 단위 오류 격리 (F02-02, F02-05). */
@Mapper
public interface IngestErrorDao {

    record NewIngestError(long fileId, int lineNo, String rawLine, String errorCode, String message) {
    }

    void insert(NewIngestError error);

    int countByFile(long fileId);

    /** 재처리 대상 오류 행(F02-06) */
    record OpenError(long errorId, long fileId, int lineNo, String rawLine) {
    }

    /**
     * 아직 처리하지 않은(OPEN) 오류 행. 파일 적재 순서 → 줄 번호 순이다.
     *
     * @param fileId null이면 모든 파일
     */
    List<OpenError> findOpen(@Param("fileId") Long fileId);

    /** 재처리로 원장에 반영됐다(또는 이미 반영된 거래와 같았다) */
    int markReprocessed(@Param("errorIds") List<Long> errorIds);

    /** 재처리에서도 반영하지 못했다. OPEN으로 두고 최신 사유로 바꾼다 */
    int updateOpenReason(@Param("errorId") long errorId, @Param("errorCode") String errorCode,
                         @Param("message") String message);
}
