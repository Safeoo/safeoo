package com.safeoo.dao.ops;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 배치 실행 이력·파일·오류 행 조회 (F07-02). Spring Batch 메타 테이블과 {@code ingest_file}을 읽기만 한다.
 *
 * <p>실행과 파일은 {@code ingest_file.job_execution_id}가 아니라 Job 파라미터 {@code fileId}로 잇는다.
 * {@code job_execution_id}에는 마지막 실행만 남아, 재시작한 파일의 앞선 실패 실행에서 파일을 찾을 수 없기 때문이다.
 */
@Mapper
public interface OpsHistoryMapper {

    String JOB_WHERE = """
            <where>
              <if test="name != null">AND i.job_name = #{name}</if>
              <if test="executionId != null">AND e.job_execution_id = #{executionId}</if>
            </where>
            """;

    /**
     * 목록에 보일 실행을 먼저 자른 뒤 Step 건수와 파일을 붙인다.
     * 건수는 두 기준을 섞지 않는다.
     * skip_count: 이 실행의 Step들이 건너뛴 행 수(실행별). 재시작하면 앞 실행과 나뉘어 합이 파일 전체가 된다.
     *   미등록 LOT처럼 Writer가 격리한 행은 Batch skip에 들어가지 않아 여기 빠진다.
     * file_error_rows: 파일의 ingest_file.error_rows(파일 누적, ingest_error 전체). 같은 파일의 실행은 모두 같은 값이다.
     */
    @Select("<script>" + """
            WITH picked AS (
              SELECT e.job_execution_id, i.job_name, e.status, e.start_time, e.end_time, e.exit_message
              FROM batch_job_execution e
              JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
            """ + JOB_WHERE + """
              ORDER BY e.start_time DESC NULLS FIRST, e.job_execution_id DESC
              LIMIT #{limit} OFFSET #{offset}
            ), counts AS (
              SELECT job_execution_id, SUM(read_count) AS read_count, SUM(write_count) AS write_count,
                     SUM(read_skip_count + process_skip_count + write_skip_count) AS skip_count
              FROM batch_step_execution
              WHERE job_execution_id IN (SELECT job_execution_id FROM picked)
              GROUP BY job_execution_id
            )
            SELECT j.job_execution_id AS execution_id, j.job_name, j.status, j.start_time, j.end_time,
                   COALESCE(c.read_count, 0)::bigint AS read_count, COALESCE(c.write_count, 0)::bigint AS write_count,
                   COALESCE(c.skip_count, 0)::bigint AS skip_count, f.error_rows AS file_error_rows,
                   f.file_id, f.file_name, j.exit_message
            FROM picked j
            LEFT JOIN counts c ON c.job_execution_id = j.job_execution_id
            LEFT JOIN batch_job_execution_params p
                   ON p.job_execution_id = j.job_execution_id AND p.parameter_name = 'fileId'
            LEFT JOIN ingest_file f ON f.file_id = p.parameter_value::bigint
            ORDER BY j.start_time DESC NULLS FIRST, j.job_execution_id DESC
            </script>
            """)
    List<JobRow> findJobs(@Param("name") String name, @Param("executionId") Long executionId,
                          @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script>" + """
            SELECT COUNT(*) FROM batch_job_execution e
            JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
            <where><if test="name != null">AND i.job_name = #{name}</if></where>
            </script>
            """)
    long countJobs(@Param("name") String name);

    @Select("""
            SELECT step_name, status, start_time, end_time, read_count, write_count,
                   read_skip_count + process_skip_count + write_skip_count AS skip_count,
                   commit_count, rollback_count
            FROM batch_step_execution
            WHERE job_execution_id = #{executionId}
            ORDER BY step_execution_id
            """)
    List<StepRow> findSteps(long executionId);

    String FILE_WHERE = """
            <where>
              <if test="status != null">AND f.status = #{status}</if>
              <if test="jobExecutionId != null">
                AND f.file_id = (SELECT p.parameter_value::bigint FROM batch_job_execution_params p
                                 WHERE p.job_execution_id = #{jobExecutionId} AND p.parameter_name = 'fileId')
              </if>
            </where>
            """;
    String FILE_SELECT = """
            SELECT f.file_id, f.file_name, s.site_code, f.file_seq, f.status, f.expected_rows, f.total_rows,
                   f.ok_rows, f.dup_rows, f.error_rows, f.job_execution_id, f.received_at, f.processed_at, f.message
            FROM ingest_file f
            LEFT JOIN site s ON s.site_id = f.site_id
            """;

    @Select("<script>" + FILE_SELECT + FILE_WHERE + """
            ORDER BY f.received_at DESC, f.file_id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<FileRow> findFiles(@Param("status") String status, @Param("jobExecutionId") Long jobExecutionId,
                            @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script> SELECT COUNT(*) FROM ingest_file f " + FILE_WHERE + "</script>")
    long countFiles(@Param("status") String status, @Param("jobExecutionId") Long jobExecutionId);

    @Select(FILE_SELECT + " WHERE f.file_id = #{fileId}")
    Optional<FileRow> findFile(long fileId);

    String ERROR_WHERE = """
            <where>
              <if test="fileId != null">AND e.file_id = #{fileId}</if>
              <if test="status != null">AND e.status = #{status}</if>
            </where>
            """;

    /** 파일을 고르지 않으면 최근 파일의 오류부터 보인다. 파일 안에서는 행 번호 순(§10.1) */
    @Select("<script>" + """
            SELECT e.error_id, e.file_id, f.file_name, e.line_no, e.error_code, e.message, e.status, e.raw_line
            FROM ingest_error e
            LEFT JOIN ingest_file f ON f.file_id = e.file_id
            """ + ERROR_WHERE + """
            ORDER BY e.file_id DESC, e.line_no, e.error_id
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ErrorRow> findErrors(@Param("fileId") Long fileId, @Param("status") String status,
                              @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script> SELECT COUNT(*) FROM ingest_error e " + ERROR_WHERE + "</script>")
    long countErrors(@Param("fileId") Long fileId, @Param("status") String status);

    record JobRow(long executionId, String jobName, String status, LocalDateTime startTime, LocalDateTime endTime,
                  long readCount, long writeCount, long skipCount, Integer fileErrorRows, Long fileId, String fileName,
                  String exitMessage) {}

    record StepRow(String stepName, String status, LocalDateTime startTime, LocalDateTime endTime,
                   long readCount, long writeCount, long skipCount, long commitCount, long rollbackCount) {}

    record FileRow(long fileId, String fileName, String siteCode, Integer fileSeq, String status,
                   Integer expectedRows, Integer totalRows, Integer okRows, Integer dupRows, Integer errorRows,
                   Long jobExecutionId, LocalDateTime receivedAt, LocalDateTime processedAt, String message) {}

    record ErrorRow(long errorId, long fileId, String fileName, Integer lineNo, String errorCode, String message,
                    String status, String rawLine) {}
}
