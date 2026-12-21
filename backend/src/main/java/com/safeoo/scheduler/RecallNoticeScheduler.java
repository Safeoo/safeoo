package com.safeoo.scheduler;

import java.time.Clock;
import java.time.LocalDate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.safeoo.service.notice.RecallNoticeService;
import com.safeoo.service.notice.RecallNoticeService.AlreadyRunningException;

/**
 * 매일 19:30 그날 공고를 수집한다 (F05-01, PROJECT_SPEC §10.3 {@code recall.cron}). 마지막 Step이 위험 브리핑 PDF를
 * 만든다(F09-01). 앞선 수집이 아직 돌고 있으면 이번 차례는 건너뛴다. 실패하면 다음 날 같은 시각이 아니라 운영자가
 * 같은 날짜로 재시작한다(실패한 날짜는 같은 JobInstance로 이어서 처리된다).
 */
@Component
public class RecallNoticeScheduler {

    private static final Logger log = LoggerFactory.getLogger(RecallNoticeScheduler.class);

    private final RecallNoticeService service;
    private final Clock clock;

    public RecallNoticeScheduler(RecallNoticeService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    @Scheduled(cron = "${safeoo.recall.cron}", zone = "Asia/Seoul")
    public void run() {
        LocalDate today = LocalDate.now(clock);
        try {
            JobExecution execution = service.run(today);
            log.info("공고 수집 {} 결과 {}", today, execution.getStatus());
        } catch (AlreadyRunningException e) {
            log.info("공고 수집 건너뜀: {}", e.getMessage());
        } catch (Exception e) {
            log.error("공고 수집 {} 실패. 같은 날짜로 재시작하면 실패한 Step부터 이어서 처리한다", today, e);
        }
    }
}
