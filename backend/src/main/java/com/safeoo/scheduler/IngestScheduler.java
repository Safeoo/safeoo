package com.safeoo.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.safeoo.service.ingest.IngestAlreadyRunningException;
import com.safeoo.service.ingest.IngestService;
import com.safeoo.service.ingest.IngestService.RunResult;

/** 거래 파일을 주기적으로 적재한다 (F02-08, PROJECT_SPEC §10.3). 앞선 적재가 아직 돌고 있으면 이번 차례는 건너뛴다. */
@Component
public class IngestScheduler {

    private static final Logger log = LoggerFactory.getLogger(IngestScheduler.class);

    private final IngestService ingestService;

    public IngestScheduler(IngestService ingestService) {
        this.ingestService = ingestService;
    }

    @Scheduled(cron = "${safeoo.ingest.cron}", zone = "Asia/Seoul")
    public void run() {
        try {
            RunResult result = ingestService.runOnce();
            log.info("주기 적재 완료: 스캔 {}, 파일 {}개", result.scanStatus(), result.files().size());
        } catch (IngestAlreadyRunningException e) {
            log.info("주기 적재 건너뜀: {}", e.getMessage());
        } catch (Exception e) {
            log.error("주기 적재 실패. 다음 주기에 다시 시도한다", e);
        }
    }
}
