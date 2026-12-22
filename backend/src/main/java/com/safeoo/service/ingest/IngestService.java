package com.safeoo.service.ingest;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.safeoo.config.FileScanJobConfig;
import com.safeoo.config.TransactionIngestJobConfig;
import com.safeoo.dao.IngestFileDao;
import com.safeoo.dao.IngestTxnDao;
import com.safeoo.domain.ingest.IngestFileStatus;

/**
 * 거래 적재 1회: fileScanJob으로 파일을 등록하고, 등록된 파일마다 transactionIngestJob을 차례로 실행한다(§10.3).
 * 스케줄러(F02-08, ⑫)와 수동 실행 API(F07-03)가 이 메서드를 부른다.
 *
 * <p>scanStep 안에서 적재 Job을 띄우지 않는 이유: Tasklet 트랜잭션 안에서 다른 Job을 실행하면 그 Job의 chunk가
 * 바깥 트랜잭션에 합류해 chunk 단위 커밋이 깨진다.
 */
@Service
public class IngestService {

    private static final Logger log = LoggerFactory.getLogger(IngestService.class);

    public record FileRun(long fileId, BatchStatus status) {
    }

    public record RunResult(BatchStatus scanStatus, List<FileRun> files) {
    }

    private final JobOperator jobOperator;
    private final Job fileScanJob;
    private final Job transactionIngestJob;
    private final IngestFileDao fileDao;
    private final IngestTxnDao txnDao;
    private final Clock clock;
    private final IngestLock lock;

    public IngestService(JobOperator jobOperator, @Qualifier("fileScanJob") Job fileScanJob,
                         @Qualifier("transactionIngestJob") Job transactionIngestJob, IngestFileDao fileDao,
                         IngestTxnDao txnDao, Clock clock, IngestLock lock) {
        this.jobOperator = jobOperator;
        this.fileScanJob = fileScanJob;
        this.transactionIngestJob = transactionIngestJob;
        this.fileDao = fileDao;
        this.txnDao = txnDao;
        this.clock = clock;
        this.lock = lock;
    }

    /** @throws IngestAlreadyRunningException 다른 적재가 돌고 있으면 아무것도 하지 않는다 */
    public RunResult runOnce() throws Exception {
        return lock.runExclusively(this::scanAndIngest);
    }

    private RunResult scanAndIngest() throws Exception {
        JobParameters scanParams = new JobParametersBuilder()
                .addLocalDateTime(FileScanJobConfig.RUN_AT, LocalDateTime.now(clock))
                .toJobParameters();
        JobExecution scan = jobOperator.start(fileScanJob, scanParams);
        if (scan.getStatus() != BatchStatus.COMPLETED) {
            log.error("파일 스캔 실패: {}", scan.getExitStatus());
            return new RunResult(scan.getStatus(), List.of());
        }

        List<FileRun> runs = new ArrayList<>();
        for (long fileId : fileDao.findIdsByStatus(IngestFileStatus.RECEIVED.name())) {
            runs.add(new FileRun(fileId, ingest(fileId)));
        }
        txnDao.reconcileTransfers(LocalDateTime.now(clock), runs.stream().map(FileRun::fileId).toList());
        return new RunResult(scan.getStatus(), runs);
    }

    /** 파일 하나가 실패해도 다음 파일은 계속 적재한다. 실패한 파일은 FAILED로 남아 재시작 대상이 된다(⑪) */
    private BatchStatus ingest(long fileId) {
        JobParameters params = new JobParametersBuilder()
                .addLong(TransactionIngestJobConfig.FILE_ID, fileId)
                .toJobParameters();
        try {
            return jobOperator.start(transactionIngestJob, params).getStatus();
        } catch (Exception e) {
            log.error("적재 Job 실행 실패 file_id={}", fileId, e);
            return BatchStatus.FAILED;
        }
    }
}
