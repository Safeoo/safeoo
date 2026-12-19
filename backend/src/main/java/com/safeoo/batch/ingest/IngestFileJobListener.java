package com.safeoo.batch.ingest;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;

import com.safeoo.config.TransactionIngestJobConfig;
import com.safeoo.dao.IngestFileDao;

/**
 * {@code transactionIngestJob} 시작·종료에 맞춰 {@code ingest_file.status}를 바꾼다(§7.3).
 * 시작: PROCESSING(재시작도 같다), 실패: FAILED. 완료 상태는 finalizeStep이 정한다.
 */
public class IngestFileJobListener implements JobExecutionListener {

    private static final int MESSAGE_LIMIT = 500;

    private final IngestFileDao fileDao;

    public IngestFileJobListener(IngestFileDao fileDao) {
        this.fileDao = fileDao;
    }

    @Override
    public void beforeJob(JobExecution jobExecution) {
        fileDao.markProcessing(fileId(jobExecution), jobExecution.getId());
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        if (jobExecution.getStatus() != BatchStatus.COMPLETED) {
            String message = jobExecution.getExitStatus().getExitDescription();
            fileDao.markFailed(fileId(jobExecution),
                    message.length() > MESSAGE_LIMIT ? message.substring(0, MESSAGE_LIMIT) : message);
        }
    }

    private static long fileId(JobExecution jobExecution) {
        return jobExecution.getJobParameters().getLong(TransactionIngestJobConfig.FILE_ID);
    }
}
