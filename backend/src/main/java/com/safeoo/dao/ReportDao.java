package com.safeoo.dao;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** {@code report}: 생성한 보고서 파일 (F09). 유형×일자당 1행이고 다시 만들면 덮어쓴다(UNIQUE, §10.3). */
@Mapper
public interface ReportDao {

    /** @param filePath 보고서 폴더 기준 상대 경로. 실패면 null이고 이전 경로를 남긴다 */
    record ReportUpsert(String reportType, LocalDate reportDate, String filePath, String status,
                        Long jobExecutionId, LocalDateTime createdAt) {
    }

    record ReportRow(long reportId, String reportType, LocalDate reportDate, String filePath, String status,
                     Long jobExecutionId, LocalDateTime createdAt) {
    }

    int upsert(ReportUpsert report);

    long count(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /** 정렬: 보고서 일자 ↓, 보고서 ID ↓ (§10.1) */
    List<ReportRow> findPage(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("limit") int limit,
                             @Param("offset") long offset);

    Optional<ReportRow> findById(long reportId);

    Optional<ReportRow> findByTypeAndDate(@Param("reportType") String reportType,
                                          @Param("reportDate") LocalDate reportDate);

    /** 보고서 원천 기준 시각: 마지막으로 만든(또는 실패한) 시각 */
    LocalDateTime findDataAsOf();
}
