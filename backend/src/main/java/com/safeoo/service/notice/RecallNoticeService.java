package com.safeoo.service.notice;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.safeoo.config.RecallNoticeJobConfig;

/**
 * 공고 수집 1회 실행. 스케줄러(매일 19:30)와 수동 실행 API(F07-03)가 부른다.
 *
 * <ul>
 *   <li>그 날짜를 처음 돌리거나 지난번에 실패했으면 {@code runDate}만으로 실행한다. 실패한 실행은 Spring Batch가
 *       같은 JobInstance로 재시작한다(RC-11·12·14).</li>
 *   <li>이미 완료된 날짜를 다시 돌리면 {@code rerunAt}을 더해 새 JobInstance로 실행한다(RC-15). 공고는 자연키·내용 해시로,
 *       후보는 UNIQUE로, 요약은 상태로 걸러지므로 다시 돌려도 결과가 늘지 않는다.</li>
 * </ul>
 */
@Service
public class RecallNoticeService {

    public static final String RERUN_AT = "rerunAt";

    private static final Logger log = LoggerFactory.getLogger(RecallNoticeService.class);

    private final JobOperator jobOperator;
    private final Job recallNoticeJob;

    public RecallNoticeService(JobOperator jobOperator, @Qualifier(RecallNoticeJobConfig.JOB_NAME) Job recallNoticeJob) {
        this.jobOperator = jobOperator;
        this.recallNoticeJob = recallNoticeJob;
    }

    public JobExecution run(LocalDate runDate) throws Exception {
        JobParameters params = new JobParametersBuilder()
                .addLocalDate(RecallNoticeJobConfig.RUN_DATE, runDate)
                .toJobParameters();
        try {
            return jobOperator.start(recallNoticeJob, params);
        } catch (JobInstanceAlreadyCompleteException e) {
            log.info("{} 공고 수집은 이미 완료됨. 새 실행으로 다시 돌린다", runDate);
            JobParameters rerun = new JobParametersBuilder(params)
                    .addLocalDateTime(RERUN_AT, LocalDateTime.now())
                    .toJobParameters();
            return jobOperator.start(recallNoticeJob, rerun);
        }
    }
}
