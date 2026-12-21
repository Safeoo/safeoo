package com.safeoo.scheduler;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.JobExecution;

import com.safeoo.service.notice.RecallNoticeService;
import com.safeoo.service.notice.RecallNoticeService.AlreadyRunningException;

/** 공고 수집 스케줄 (§10.3 {@code recall.cron} 19:30, 동일 Job 동시 실행 방지). Spring 없이 호출 규칙만 본다 */
class RecallNoticeSchedulerTest {

    /** 2026-12-16 19:30 KST = 10:30 UTC */
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T10:30:00Z"), ZoneId.of("Asia/Seoul"));
    private final RecallNoticeService service = mock(RecallNoticeService.class);
    private final RecallNoticeScheduler scheduler = new RecallNoticeScheduler(service, clock);

    @Test
    @DisplayName("오늘(KST) 날짜를 runDate로 수집한다")
    void run_today() throws Exception {
        when(service.run(LocalDate.of(2026, 12, 16))).thenReturn(mock(JobExecution.class));

        scheduler.run();

        verify(service).run(LocalDate.of(2026, 12, 16));
    }

    @Test
    @DisplayName("KST 자정 직후면 UTC로는 전날이어도 KST 날짜를 쓴다")
    void run_kstDate() throws Exception {
        Clock afterMidnight = Clock.fixed(Instant.parse("2026-12-16T15:10:00Z"), ZoneId.of("Asia/Seoul")); // 12-17 00:10
        when(service.run(LocalDate.of(2026, 12, 17))).thenReturn(mock(JobExecution.class));

        new RecallNoticeScheduler(service, afterMidnight).run();


        verify(service).run(LocalDate.of(2026, 12, 17));
    }

    @Test
    @DisplayName("이미 돌고 있거나 실패해도 스케줄러 스레드로 예외를 던지지 않는다(다음 차례·재시작에 맡긴다)")
    void run_failures_swallowed() throws Exception {
        doThrow(new AlreadyRunningException()).doThrow(new IllegalStateException("I0490 실패"))
                .when(service).run(LocalDate.of(2026, 12, 16));

        assertThatCode(scheduler::run).doesNotThrowAnyException();
        assertThatCode(scheduler::run).doesNotThrowAnyException();
        verify(service, times(2)).run(LocalDate.of(2026, 12, 16));
    }
}
