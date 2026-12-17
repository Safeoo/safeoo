package com.safeoo.dao;

import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** {@code ingest_file}: 수신 파일 등록과 처리 상태 (PROJECT_SPEC §7.3, F02-01). */
@Mapper
public interface IngestFileDao {

    record IngestFile(long fileId, Integer siteId, String siteCode, String fileName, Integer fileSeq,
                      String sha256, Integer expectedRows, String status) {
    }

    record NewIngestFile(Integer siteId, String fileName, Integer fileSeq, String sha256, Integer expectedRows,
                         String status, String message) {
    }

    Optional<IngestFile> findByFileName(String fileName);

    Optional<IngestFile> findById(long fileId);

    /** @return 새 file_id */
    long insert(NewIngestFile file);

    /** 처리 순서: 사업장, seq 순 */
    List<Long> findIdsByStatus(String status);

    int markProcessing(@Param("fileId") long fileId, @Param("jobExecutionId") long jobExecutionId);

    int markFailed(@Param("fileId") long fileId, @Param("message") String message);

    int complete(@Param("fileId") long fileId, @Param("status") String status, @Param("totalRows") int totalRows,
                 @Param("okRows") int okRows, @Param("dupRows") int dupRows, @Param("errorRows") int errorRows);
}
