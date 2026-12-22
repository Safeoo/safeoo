package com.safeoo.config;

import java.time.Clock;
import java.util.List;

import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.file.FlatFileItemReader;
import org.springframework.batch.infrastructure.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.transaction.PlatformTransactionManager;

import com.safeoo.batch.FailureCauseListener;
import com.safeoo.batch.ingest.IngestFileJobListener;
import com.safeoo.batch.ingest.IngestFileMover;
import com.safeoo.batch.ingest.IngestSkipListener;
import com.safeoo.batch.ingest.MasterCodes;
import com.safeoo.batch.ingest.RowValidationException;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.RowValidator.ValidationContext;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.batch.ingest.TxnRowLineMapper;
import com.safeoo.batch.ingest.TxnWriter;
import com.safeoo.batch.ingest.ValidTxn;
import com.safeoo.batch.ingest.ValidateProcessor;
import com.safeoo.batch.tasklet.IngestFinalizeTasklet;
import com.safeoo.dao.IngestErrorDao;
import com.safeoo.dao.IngestFileDao;
import com.safeoo.dao.IngestFileDao.IngestFile;
import com.safeoo.dao.IngestTxnDao;
import com.safeoo.dao.MasterCodeDao;

/**
 * {@code transactionIngestJob(fileId)}: 등록된 거래 파일 하나를 원장·재고에 적재한다 (PROJECT_SPEC §10.3, F02-02~05).
 * loadStep(chunk: Reader → ValidateProcessor → TxnWriter) → finalizeStep(건수·상태·archive).
 * fileId가 식별 파라미터라 파일 하나 = JobInstance 하나다. 실패한 파일은 같은 fileId로 재시작한다(⑪).
 */
@Configuration
@EnableConfigurationProperties(IngestProperties.class)
public class TransactionIngestJobConfig {

    public static final String JOB_NAME = "transactionIngestJob";
    public static final String LOAD_STEP = "loadStep";
    public static final String FILE_ID = "fileId";

    @Bean
    Job transactionIngestJob(JobRepository jobRepository, Step loadStep, Step finalizeStep, IngestFileDao fileDao) {
        return new JobBuilder(JOB_NAME, jobRepository)
                // 종료 리스너는 등록의 반대 순서로 돈다. 원인을 먼저 정리해야 파일 메시지에도 같은 원인이 남는다
                .listener(new IngestFileJobListener(fileDao))
                .listener(new FailureCauseListener())
                .start(loadStep)
                .next(finalizeStep)
                .build();
    }

    @Bean
    Step loadStep(JobRepository jobRepository, PlatformTransactionManager transactionManager, IngestProperties properties,
                  FlatFileItemReader<TxnRow> txnReader, ValidateProcessor validateProcessor, TxnWriter txnWriter,
                  IngestSkipListener ingestSkipListener) {
        return new StepBuilder(LOAD_STEP, jobRepository)
                .<TxnRow, ValidTxn>chunk(properties.chunkSize())
                .transactionManager(transactionManager)
                .reader(txnReader)
                .processor(validateProcessor)
                .writer(txnWriter)
                .listener(txnWriter)
                .faultTolerant()
                // 검증 오류만 Skip한다. DB 오류 같은 나머지는 Step을 실패시켜 재시작(⑪)으로 처리한다
                .skipPolicy((t, skipCount) -> t instanceof RowValidationException)
                .skipListener(ingestSkipListener)
                .build();
    }

    @Bean
    Step finalizeStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                      IngestFileDao fileDao, IngestErrorDao errorDao, IngestTxnDao txnDao, IngestFileMover mover,
                      IngestProperties properties, Clock clock) {
        return new StepBuilder("finalizeStep", jobRepository)
                .tasklet(new IngestFinalizeTasklet(jobRepository, fileDao, errorDao, txnDao, mover, properties, clock),
                        transactionManager)
                .build();
    }

    @Bean
    @StepScope
    FlatFileItemReader<TxnRow> txnReader(@Value("#{jobParameters['fileId']}") Long fileId, IngestFileDao fileDao,
                                         IngestProperties properties) {
        IngestFile file = fileDao.findById(fileId).orElseThrow();
        return new FlatFileItemReaderBuilder<TxnRow>()
                .name("txnReader")
                .resource(new FileSystemResource(properties.inboxDir().resolve(file.siteCode()).resolve(file.fileName())))
                .encoding("UTF-8")
                .linesToSkip(1)
                .lineMapper(new TxnRowLineMapper())
                .build();
    }

    @Bean
    @StepScope
    ValidateProcessor validateProcessor(@Value("#{jobParameters['fileId']}") Long fileId, List<RowValidator> validators,
                                        IngestFileDao fileDao, MasterCodeDao masterDao) {
        IngestFile file = fileDao.findById(fileId).orElseThrow();
        return new ValidateProcessor(validators, new ValidationContext(file.siteCode(), MasterCodes.load(masterDao)));
    }

    @Bean
    @StepScope
    TxnWriter txnWriter(@Value("#{jobParameters['fileId']}") Long fileId, IngestTxnDao txnDao, IngestErrorDao errorDao) {
        return new TxnWriter(txnDao, errorDao, fileId);
    }

    @Bean
    @StepScope
    IngestSkipListener ingestSkipListener(@Value("#{jobParameters['fileId']}") Long fileId, IngestErrorDao errorDao) {
        return new IngestSkipListener(errorDao, fileId);
    }
}
