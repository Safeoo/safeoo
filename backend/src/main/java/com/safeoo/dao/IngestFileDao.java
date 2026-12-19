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

    /**
     * 처리 순서: 파일명의 생성 시각 → 사업장 → seq. 먼저 만든 LOT을 뒤의 이동 입고가 찾을 수 있게 시각을 먼저 본다.
     * received_at은 한 번에 스캔한 파일이 모두 같아 쓰지 않는다. 생성 시각이 같으면 site_id 순이다.
     */
    List<Long> findIdsByStatus(String status);

    int markProcessing(@Param("fileId") long fileId, @Param("jobExecutionId") long jobExecutionId);

    int markFailed(@Param("fileId") long fileId, @Param("message") String message);

    /** 완료된 파일 순번과 원장 발생 시각으로 사업장 수신 상태를 갱신한다. */
    void refreshSiteFeed(@Param("siteId") int siteId);

    int complete(@Param("fileId") long fileId, @Param("status") String status, @Param("totalRows") int totalRows,
                 @Param("okRows") int okRows, @Param("dupRows") int dupRows, @Param("errorRows") int errorRows);
}
