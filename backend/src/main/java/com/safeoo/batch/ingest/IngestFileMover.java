package com.safeoo.batch.ingest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * CSV와 {@code .done}을 함께 옮긴다. DB 트랜잭션 안에서 부르면 커밋된 뒤에 옮긴다.
 * 커밋 전에 옮기면, 커밋이 실패했을 때 DB는 처리 전인데 파일은 사라져 다시 처리할 수 없다.
 */
@Component
public class IngestFileMover {

    private static final Logger log = LoggerFactory.getLogger(IngestFileMover.class);

    public void moveAfterCommit(Path csv, Path targetDir) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    moveQuietly(csv, targetDir);
                }
            });
        } else {
            moveQuietly(csv, targetDir);
        }
    }

    public static Path doneOf(Path csv) {
        String name = csv.getFileName().toString();
        return csv.resolveSibling(name.substring(0, name.length() - ".csv".length()) + ".done");
    }

    /** 커밋 뒤라 되돌릴 수 없다. 실패하면 파일이 inbox에 남고, 다음 스캔에서 DUPLICATE_FILE로 걸러진다 */
    private static void moveQuietly(Path csv, Path targetDir) {
        try {
            Files.createDirectories(targetDir);
            move(csv, targetDir);
            move(doneOf(csv), targetDir);
        } catch (IOException | UncheckedIOException e) {
            log.error("파일 이동 실패: {} → {}", csv, targetDir, e);
        }
    }

    private static void move(Path source, Path targetDir) throws IOException {
        if (Files.exists(source)) {
            Files.move(source, targetDir.resolve(source.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
