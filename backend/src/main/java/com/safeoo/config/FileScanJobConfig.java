package com.safeoo.config;

import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import com.safeoo.batch.FailureCauseListener;
import com.safeoo.batch.ingest.IngestFileMover;
import com.safeoo.batch.tasklet.FileScanTasklet;
import com.safeoo.dao.IngestFileDao;
import com.safeoo.dao.MasterCodeDao;

/** {@code fileScanJob(runAt)}: inbox의 거래 파일을 검사해 {@code ingest_file}에 등록한다 (F02-01, §10.3). */
@Configuration
public class FileScanJobConfig {

    public static final String JOB_NAME = "fileScanJob";
    public static final String RUN_AT = "runAt";

    @Bean
    Job fileScanJob(JobRepository jobRepository, Step scanStep) {
        return new JobBuilder(JOB_NAME, jobRepository).listener(new FailureCauseListener()).start(scanStep).build();
    }

    @Bean
    Step scanStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                  IngestProperties properties, IngestFileDao fileDao, MasterCodeDao masterDao, IngestFileMover mover) {
        return new StepBuilder("scanStep", jobRepository)
                .tasklet(new FileScanTasklet(properties, fileDao, masterDao, mover), transactionManager)
                .build();
    }
}
