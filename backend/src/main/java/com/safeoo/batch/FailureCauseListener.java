package com.safeoo.batch;

import java.util.List;

import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.core.NestedExceptionUtils;

/**
 * 실패한 Job의 종료 메시지를 가장 안쪽 원인으로 바꿔 실행 이력(F07-02)에 남긴다.
 *
 * <p>Batch는 스택 트레이스를 바깥 예외부터 2,500자까지만 저장한다. chunk 오류는 겉이 항상
 * "Unable to process chunk"라 DB 오류 같은 실제 원인이 잘려 나간다. 전체 스택 트레이스는 서버 로그에 있다.
 */
public class FailureCauseListener implements JobExecutionListener {

    @Override
    public void afterJob(JobExecution jobExecution) {
        List<Throwable> failures = jobExecution.getAllFailureExceptions();
        if (!jobExecution.getStatus().isUnsuccessful() || failures.isEmpty()) {
            return;
        }
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(failures.get(0));
        jobExecution.setExitStatus(new ExitStatus(jobExecution.getExitStatus().getExitCode(), cause.toString()));
    }
}
