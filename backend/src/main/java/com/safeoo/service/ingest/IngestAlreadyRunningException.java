package com.safeoo.service.ingest;

/** 거래 적재가 이미 돌고 있다. 스케줄러는 건너뛰고, 수동 실행 API(F07-03)는 409 JOB_ALREADY_RUNNING으로 답한다. */
public class IngestAlreadyRunningException extends RuntimeException {

    public IngestAlreadyRunningException() {
        super("거래 적재가 이미 실행 중입니다.");
    }
}
