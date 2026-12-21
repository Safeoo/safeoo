package com.safeoo.service.ops;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.safeoo.dao.ops.OpsHistoryMapper;
import com.safeoo.dao.ops.OpsHistoryMapper.ErrorRow;
import com.safeoo.dao.ops.OpsHistoryMapper.FileRow;
import com.safeoo.dao.ops.OpsHistoryMapper.JobRow;
import com.safeoo.dao.ops.OpsHistoryMapper.StepRow;
import com.safeoo.domain.ingest.IngestErrorStatus;
import com.safeoo.domain.ingest.IngestFileStatus;

/** 배치 실행 이력·처리량·오류 조회 (F07-02, SCR-10). 목록과 전체 건수가 같은 시점을 보도록 REPEATABLE READ로 읽는다. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class OpsHistoryService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final OpsHistoryMapper mapper;
    private final Clock clock;

    public OpsHistoryService(OpsHistoryMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public Page<JobRun> jobs(String name, int page, int size) {
        List<JobRun> content = mapper.findJobs(name, null, size, (long) page * size).stream()
                .map(OpsHistoryService::toJobRun).toList();
        return page(content, page, size, mapper.countJobs(name));
    }

    public Optional<JobDetail> job(long executionId) {
        return mapper.findJobs(null, executionId, 1, 0).stream().findFirst()
                .map(row -> new JobDetail(toJobRun(row),
                        mapper.findSteps(executionId).stream().map(OpsHistoryService::toStepRun).toList()));
    }

    public Page<IngestFileView> files(IngestFileStatus status, Long jobExecutionId, int page, int size) {
        String statusName = status == null ? null : status.name();
        List<IngestFileView> content = mapper.findFiles(statusName, jobExecutionId, size, (long) page * size).stream()
                .map(OpsHistoryService::toFileView).toList();
        return page(content, page, size, mapper.countFiles(statusName, jobExecutionId));
    }

    public Optional<IngestFileView> file(long fileId) {
        return mapper.findFile(fileId).map(OpsHistoryService::toFileView);
    }

    public Page<ErrorRow> errors(Long fileId, IngestErrorStatus status, int page, int size) {
        String statusName = status == null ? null : status.name();
        return page(mapper.findErrors(fileId, statusName, size, (long) page * size), page, size,
                mapper.countErrors(fileId, statusName));
    }

    /** 운영 이력은 원천이 이 DB라 조회 시각이 곧 기준 시각이다. */
    private <T> Page<T> page(List<T> content, int page, int size, long total) {
        return new Page<>(content, page, size, total, clock.instant().atZone(KST).toOffsetDateTime());
    }

    private static JobRun toJobRun(JobRow row) {
        Long durationMs = durationMs(row.startTime(), row.endTime());
        return new JobRun(row.executionId(), row.jobName(), row.status(), kst(row.startTime()), kst(row.endTime()),
                durationMs, row.readCount(), row.writeCount(), row.skipCount(), row.fileErrorRows(),
                rowsPerSecond(row.readCount(), durationMs), row.fileId(), row.fileName(),
                FailureReason.of(row.exitMessage()));
    }

    private static StepRun toStepRun(StepRow row) {
        return new StepRun(row.stepName(), row.status(), kst(row.startTime()), kst(row.endTime()),
                durationMs(row.startTime(), row.endTime()), row.readCount(), row.writeCount(), row.skipCount(),
                row.commitCount(), row.rollbackCount());
    }

    private static IngestFileView toFileView(FileRow row) {
        return new IngestFileView(row.fileId(), row.fileName(), row.siteCode(), row.fileSeq(), row.status(),
                row.expectedRows(), row.totalRows(), row.okRows(), row.dupRows(), row.errorRows(),
                row.jobExecutionId(), kst(row.receivedAt()), kst(row.processedAt()), FailureReason.of(row.message()));
    }

    /** 처리량(rows/s) = 읽은 행 수 ÷ Job 실행 시간(NFR-PERF-01). 실행 중이거나 읽은 행이 없으면 값이 없다. */
    static Double rowsPerSecond(long readCount, Long durationMs) {
        if (readCount == 0 || durationMs == null || durationMs == 0) {
            return null;
        }
        return Math.round(readCount * 10_000.0 / durationMs) / 10.0;
    }

    private static Long durationMs(LocalDateTime start, LocalDateTime end) {
        return start == null || end == null ? null : Duration.between(start, end).toMillis();
    }

    private static OffsetDateTime kst(LocalDateTime time) {
        return time == null ? null : time.atZone(KST).toOffsetDateTime();
    }

    public record Page<T>(List<T> content, int page, int size, long total, OffsetDateTime dataAsOf) {}

    /**
     * @param skipCount 이 실행에서 건너뛴 행 수. Writer가 격리한 행(미등록 LOT)은 들어가지 않는다
     * @param fileErrorRows 파일의 누적 오류 행 수({@code ingest_file.error_rows}). 파일이 없거나 아직 집계 전이면 null
     */
    public record JobRun(long executionId, String jobName, String status, OffsetDateTime startedAt,
                         OffsetDateTime endedAt, Long durationMs, long readCount, long writeCount, long skipCount,
                         Integer fileErrorRows, Double rowsPerSecond, Long fileId, String fileName,
                         String failureReason) {}

    public record StepRun(String stepName, String status, OffsetDateTime startedAt, OffsetDateTime endedAt,
                          Long durationMs, long readCount, long writeCount, long skipCount, long commitCount,
                          long rollbackCount) {}

    public record JobDetail(JobRun job, List<StepRun> steps) {}

    public record IngestFileView(long fileId, String fileName, String siteCode, Integer fileSeq, String status,
                                 Integer expectedRows, Integer totalRows, Integer okRows, Integer dupRows,
                                 Integer errorRows, Long jobExecutionId, OffsetDateTime receivedAt,
                                 OffsetDateTime processedAt, String message) {}
}
