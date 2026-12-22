package com.safeoo.service.ingest;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.safeoo.config.FileScanJobConfig;
import com.safeoo.config.TransactionIngestJobConfig;
import com.safeoo.dao.IngestFileDao;
import com.safeoo.dao.IngestTxnDao;

/**
 * 거래 적재 1회: fileScanJob으로 파일을 등록하고, 등록된 파일마다 transactionIngestJob을 차례로 실행한다(§10.3).
 * 스케줄러(F02-08, ⑫)와 수동 실행 API(F07-03)가 이 메서드를 부른다.
 *
 * <p>scanStep 안에서 적재 Job을 띄우지 않는 이유: Tasklet 트랜잭션 안에서 다른 Job을 실행하면 그 Job의 chunk가
 * 바깥 트랜잭션에 합류해 chunk 단위 커밋이 깨진다.
 *
 * <p>장애 복구(⑪, docs/RECOVERY_SCENARIOS.md RC-01~05): 적재 잠금을 잡은 뒤 먼저 끊긴 실행을 정리한다. 잠금이 있으면 다른
 * 적재가 돌 수 없으므로, 실행 중으로 남은 Batch 실행과 처리 중으로 남은 파일은 앱 강제 종료·DB 장애로 끊긴 것이다. 이것을
 * 실패로 바꾸고, 실패한 파일은 새 파일과 함께 같은 fileId로 다시 실행한다. Spring Batch가 같은 JobInstance를 재시작해
 * 마지막으로 커밋한 chunk 다음부터 읽고, 끝난 Step(loadStep)은 다시 돌지 않는다. 같은 파일이 계속 실패하면
 * {@link #MAX_AUTO_ATTEMPTS}번째 실행 뒤로는 자동으로 다시 돌리지 않는다(원인을 고친 뒤 운영자가 재시작).
 */
@Service
public class IngestService {

    private static final Logger log = LoggerFactory.getLogger(IngestService.class);
    /** 파일 하나(JobInstance)를 자동으로 실행하는 최대 횟수(첫 실행 포함) */
    static final int MAX_AUTO_ATTEMPTS = 3;
    static final String INTERRUPTED = "처리 중 중단됨(앱 종료·DB 장애). 다음 적재에서 같은 fileId로 이어서 처리한다";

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
    private final JobRepository jobRepository;

    public IngestService(JobOperator jobOperator, @Qualifier("fileScanJob") Job fileScanJob,
                         @Qualifier("transactionIngestJob") Job transactionIngestJob, IngestFileDao fileDao,
                         IngestTxnDao txnDao, Clock clock, IngestLock lock, JobRepository jobRepository) {
        this.jobRepository = jobRepository;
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
        recoverInterrupted();
        JobParameters scanParams = new JobParametersBuilder()
                .addLocalDateTime(FileScanJobConfig.RUN_AT, LocalDateTime.now(clock))
                .toJobParameters();
        JobExecution scan = jobOperator.start(fileScanJob, scanParams);
        if (scan.getStatus() != BatchStatus.COMPLETED) {
            log.error("파일 스캔 실패: {}", scan.getExitStatus());
            return new RunResult(scan.getStatus(), List.of());
        }

        List<FileRun> runs = new ArrayList<>();
        for (long fileId : fileDao.findIdsToLoad()) {
            JobParameters params = params(fileId);
            int attempts = attempts(params);
            if (attempts >= MAX_AUTO_ATTEMPTS) {
                log.warn("자동 재시작 한도({}회)에 이르러 건너뜀 file_id={}. 원인을 고친 뒤 재시작한다", attempts, fileId);
                continue;
            }
            if (attempts > 0) {
                releaseUnknown(params);
                log.info("실패한 파일 재시작 file_id={} ({}번째 실행)", fileId, attempts + 1);
            }
            runs.add(new FileRun(fileId, ingest(params)));
        }
        txnDao.reconcileTransfers(LocalDateTime.now(clock), runs.stream().map(FileRun::fileId).toList());
        return new RunResult(scan.getStatus(), runs);
    }

    /**
     * 끊긴 실행을 실패로 정리한다. 반드시 적재 잠금 안에서 부른다. Spring Batch {@code recover}는 실행 중으로 남은 Job·Step
     * 실행을 FAILED로 바꿔 같은 JobInstance로 재시작할 수 있게 한다.
     */
    private void recoverInterrupted() {
        for (String jobName : List.of(FileScanJobConfig.JOB_NAME, TransactionIngestJobConfig.JOB_NAME)) {
            for (JobExecution execution : jobRepository.findRunningJobExecutions(jobName)) {
                jobOperator.recover(execution);
                log.warn("끊긴 실행을 실패로 정리 {} execution_id={}", jobName, execution.getId());
            }
        }
        int files = fileDao.failInterrupted(INTERRUPTED);
        if (files > 0) {
            log.warn("처리 중으로 남은 파일 {}개를 실패로 바꿈. 이번 적재에서 재시작한다", files);
        }
    }

    /**
     * 롤백을 확인하지 못한 실행(UNKNOWN, 예: chunk 도중 DB 연결이 끊김)을 실패로 바꿔 재시작할 수 있게 한다. Spring Batch는
     * UNKNOWN에서 재시작을 거부한다(반쯤 커밋됐을 수 있어서). 이 Job에서는 안전하다: chunk의 거래·잔량과 Step의 읽은 위치는
     * 같은 DB 트랜잭션으로 함께 커밋되거나 함께 롤백되고, 원장 INSERT는 (사업장, 거래 ID)로 멱등이라 다시 읽어도 두 번 반영되지
     * 않는다(RC-05).
     */
    private void releaseUnknown(JobParameters params) {
        JobExecution last = jobRepository.getLastJobExecution(TransactionIngestJobConfig.JOB_NAME, params);
        if (last == null || last.getStatus() != BatchStatus.UNKNOWN) {
            return;
        }
        ExitStatus exit = ExitStatus.FAILED.addExitDescription("UNKNOWN을 실패로 정리: 멱등 적재라 재시작해도 중복 반영 없음");
        for (StepExecution step : last.getStepExecutions()) {
            if (step.getStatus() == BatchStatus.UNKNOWN) {
                step.setStatus(BatchStatus.FAILED);
                step.setExitStatus(exit);
                jobRepository.update(step);
            }
        }
        last.setStatus(BatchStatus.FAILED);
        last.setExitStatus(exit);
        jobRepository.update(last);
        log.warn("롤백을 확인하지 못한 실행을 실패로 정리 execution_id={}", last.getId());
    }

    private static JobParameters params(long fileId) {
        return new JobParametersBuilder()
                .addLong(TransactionIngestJobConfig.FILE_ID, fileId)
                .toJobParameters();
    }

    /** 이 파일(JobInstance)을 실행한 횟수. 처음이면 0 */
    private int attempts(JobParameters params) {
        JobInstance instance = jobRepository.getJobInstance(TransactionIngestJobConfig.JOB_NAME, params);
        return instance == null ? 0 : jobRepository.getJobExecutions(instance).size();
    }

    /** 파일 하나가 실패해도 다음 파일은 계속 적재한다. 실패한 파일은 FAILED로 남아 다음 적재에서 재시작된다 */
    private BatchStatus ingest(JobParameters params) {
        long fileId = params.getLong(TransactionIngestJobConfig.FILE_ID);
        try {
            return jobOperator.start(transactionIngestJob, params).getStatus();
        } catch (Exception e) {
            log.error("적재 Job 실행 실패 file_id={}", fileId, e);
            return BatchStatus.FAILED;
        }
    }
}
