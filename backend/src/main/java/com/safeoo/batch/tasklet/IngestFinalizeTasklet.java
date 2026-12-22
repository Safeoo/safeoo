package com.safeoo.batch.tasklet;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import com.safeoo.batch.ingest.IngestFileMover;
import com.safeoo.batch.ingest.TxnWriter;
import com.safeoo.config.IngestProperties;
import com.safeoo.config.TransactionIngestJobConfig;
import com.safeoo.dao.IngestErrorDao;
import com.safeoo.dao.IngestFileDao;
import com.safeoo.dao.IngestFileDao.IngestFile;
import com.safeoo.dao.IngestTxnDao;
import com.safeoo.domain.ingest.IngestFileStatus;

/**
 * transactionIngestJob의 finalizeStep (§10.3): 건수 집계, 상태 확정, archive 이동.
 * 건수는 loadStep의 ExecutionContext와 {@code ingest_error}에서 읽는다. 재시작해서 loadStep이 이전 실행에서 끝났어도
 * 마지막 loadStep 실행을 찾아 읽으므로 건수가 빠지지 않는다.
 */
public class IngestFinalizeTasklet implements Tasklet {

    private static final Logger log = LoggerFactory.getLogger(IngestFinalizeTasklet.class);

    private final JobRepository jobRepository;
    private final IngestFileDao fileDao;
    private final IngestErrorDao errorDao;
    private final IngestTxnDao txnDao;
    private final IngestFileMover mover;
    private final IngestProperties properties;
    private final Clock clock;

    public IngestFinalizeTasklet(JobRepository jobRepository, IngestFileDao fileDao, IngestErrorDao errorDao,
                                 IngestTxnDao txnDao, IngestFileMover mover, IngestProperties properties, Clock clock) {
        this.jobRepository = jobRepository;
        this.fileDao = fileDao;
        this.errorDao = errorDao;
        this.txnDao = txnDao;
        this.mover = mover;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        JobExecution job = contribution.getStepExecution().getJobExecution();
        long fileId = job.getJobParameters().getLong(TransactionIngestJobConfig.FILE_ID);
        IngestFile file = fileDao.findById(fileId).orElseThrow();

        StepExecution load = jobRepository.getLastStepExecution(job.getJobInstance(), TransactionIngestJobConfig.LOAD_STEP);
        ExecutionContext counts = load.getExecutionContext();
        int ok = counts.getInt(TxnWriter.OK_ROWS, 0);
        int dup = counts.getInt(TxnWriter.DUP_ROWS, 0);
        int errors = errorDao.countByFile(fileId);
        int total = file.expectedRows();
        if (ok + dup + errors != total) {
            log.warn("행 수가 맞지 않음 file_id={}: 정상 {} + 중복 {} + 오류 {} ≠ 전체 {}", fileId, ok, dup, errors, total);
        }

        IngestFileStatus status = errors > 0 ? IngestFileStatus.COMPLETED_WITH_ERRORS : IngestFileStatus.COMPLETED;
        // 같은 사업장의 완료 기록을 직렬화해 두 파일의 동시 완료가 누락 스냅샷을 덮어쓰지 않게 한다.
        txnDao.lockSites(List.of(file.siteId()));
        fileDao.complete(fileId, status.name(), total, ok, dup, errors);
        fileDao.refreshSiteFeed(file.siteId());

        String day = LocalDate.now(clock).format(DateTimeFormatter.BASIC_ISO_DATE);
        mover.moveAfterCommit(properties.inboxDir().resolve(file.siteCode()).resolve(file.fileName()),
                properties.archiveDir().resolve(day));
        log.info("파일 적재 완료 {} {}: 전체 {}, 정상 {}, 중복 {}, 오류 {}", file.fileName(), status, total, ok, dup, errors);
        return RepeatStatus.FINISHED;
    }
}
