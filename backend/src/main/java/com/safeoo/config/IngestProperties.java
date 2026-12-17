package com.safeoo.config;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 거래 파일 적재 설정 (PROJECT_SPEC §8.2 파일, §10.3 Batch).
 *
 * @param dataDir {@code inbox/}, {@code archive/}, {@code rejected/}의 상위 폴더. 기본값은 backend/에서 실행할 때의 저장소 {@code data/}
 * @param chunkSize {@code transactionIngestJob} loadStep의 chunk 크기(= 커밋 단위)
 */
@ConfigurationProperties("safeoo.ingest")
public record IngestProperties(
        @DefaultValue("../data") Path dataDir,
        @DefaultValue("1000") int chunkSize) {

    public Path inboxDir() {
        return dataDir.resolve("inbox");
    }

    public Path archiveDir() {
        return dataDir.resolve("archive");
    }

    public Path rejectedDir() {
        return dataDir.resolve("rejected");
    }
}
