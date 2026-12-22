package com.safeoo.service.notice;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;

import javax.sql.DataSource;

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
 *
 * <p>같은 Job은 한 번에 하나만 돈다(§10.3 "동일 Job 동시 실행 방지"). 스케줄과 수동 실행이 겹치면 뒤 요청은
 * {@link AlreadyRunningException}이다. 거래 적재와 같은 이유로 PostgreSQL advisory lock을 쓴다: 앱이 강제 종료되면
 * 연결이 끊기며 잠금도 풀려, 실행 이력의 "실행 중"이 남아 영영 막히는 일이 없다.
 */
@Service
public class RecallNoticeService {

    public static final String RERUN_AT = "rerunAt";
    /** 이 DB에서 공고 수집을 뜻하는 잠금 번호(거래 적재 5_200_012와 다르게) */
    static final long LOCK_KEY = 5_200_051L;

    private static final Logger log = LoggerFactory.getLogger(RecallNoticeService.class);

    private final JobOperator jobOperator;
    private final Job recallNoticeJob;
    private final DataSource dataSource;

    public RecallNoticeService(JobOperator jobOperator, @Qualifier(RecallNoticeJobConfig.JOB_NAME) Job recallNoticeJob,
                               DataSource dataSource) {
        this.jobOperator = jobOperator;
        this.recallNoticeJob = recallNoticeJob;
        this.dataSource = dataSource;
    }

    /** @throws AlreadyRunningException 공고 수집이 이미 돌고 있다 */
    public JobExecution run(LocalDate runDate) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            if (!lock(connection, "SELECT pg_try_advisory_lock(" + LOCK_KEY + ")")) {
                throw new AlreadyRunningException();
            }
            try {
                return start(runDate);
            } finally {
                // 연결은 풀로 돌아갈 뿐 끊기지 않으므로 직접 푼다
                lock(connection, "SELECT pg_advisory_unlock(" + LOCK_KEY + ")");
            }
        }
    }

    private JobExecution start(LocalDate runDate) throws Exception {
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

    private static boolean lock(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() && result.getBoolean(1);
        }
    }

    /** 공고 수집이 이미 돌고 있다. 스케줄은 이번 차례를 건너뛰고, 수동 실행 API는 409 {@code JOB_ALREADY_RUNNING} */
    public static class AlreadyRunningException extends RuntimeException {
        public AlreadyRunningException() {
            super("공고 수집이 이미 실행 중입니다.");
        }
    }
}
