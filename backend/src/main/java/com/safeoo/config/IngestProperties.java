package com.safeoo.config;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 거래 파일 적재 설정 (PROJECT_SPEC §8.2 파일, §10.3 Batch).
 *
 * @param dataDir {@code inbox/}, {@code archive/}, {@code rejected/}의 상위 폴더. 기본값은 backend/에서 실행할 때의 저장소 {@code data/}.
 *                {@code Path}로 받으면 Boot가 웹 리소스 경로로 바꾸다 {@code ../}에서 시작이 실패해서 문자열로 받는다
 * @param chunkSize {@code transactionIngestJob} loadStep의 chunk 크기(= 커밋 단위)
 */
@ConfigurationProperties("safeoo.ingest")
public record IngestProperties(
        @DefaultValue("../data") String dataDir,
        @DefaultValue("1000") int chunkSize) {

    public Path inboxDir() {
        return Path.of(dataDir, "inbox");
    }

    public Path archiveDir() {
        return Path.of(dataDir, "archive");
    }

    public Path rejectedDir() {
        return Path.of(dataDir, "rejected");
    }
}
