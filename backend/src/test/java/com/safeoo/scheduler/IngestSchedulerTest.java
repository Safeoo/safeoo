package com.safeoo.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.FileSystemUtils;

import com.safeoo.service.ingest.IngestAlreadyRunningException;
import com.safeoo.service.ingest.IngestService;
import com.safeoo.support.IngestInvariants;
import com.safeoo.support.IngestTestDb;

/**
 * 주기 적재와 동시 실행 방지 (F02-08, 실제 PostgreSQL). 1초마다 도는 스케줄러로 확인한다.
 * 스케줄러가 다른 테스트의 DB를 건드리지 않게 끝나면 컨텍스트를 닫는다.
 */
@SpringBootTest(properties = "safeoo.ingest.cron=* * * * * *")
@DirtiesContext
class IngestSchedulerTest {

    private static final Path SAMPLE_DIR = Path.of("../docs/samples/inbox/F01");
    private static final Path DATA_DIR = createDataDir();
    /** IngestLock.KEY와 같은 값. 다른 앱이 적재 중인 상황을 만든다 */
    private static final long LOCK_KEY = 5_200_012L;

    @DynamicPropertySource
    static void dataDir(DynamicPropertyRegistry registry) {
        registry.add("safeoo.ingest.data-dir", DATA_DIR::toString);
    }

    @Autowired
    IngestService ingestService;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    DataSource dataSource;

    @BeforeEach
    void setUp() throws Exception {
        // 스케줄러가 도는 중에 비우지 않도록 잠금을 잡고 준비한다
        whileLockedElsewhere(() -> {
            IngestTestDb.resetWithTestMaster(jdbc, dataSource);
            FileSystemUtils.deleteRecursively(DATA_DIR);
            Files.createDirectories(DATA_DIR);
        });
    }

    @Test
    @DisplayName("아무도 요청하지 않아도 주기마다 새 파일을 적재한다")
    void schedule_newFile_ingestedWithoutRequest() throws Exception {
        // when
        givenSample();
        // then
        waitUntil("SELECT count(*) FROM ingest_file WHERE status = 'COMPLETED'", 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory_txn", Integer.class)).isEqualTo(8);
        new IngestInvariants(jdbc).assertAll();
    }

    @Test
    @DisplayName("다른 곳에서 적재 중이면 건너뛰고, 끝나면 다음 주기에 적재한다")
    void schedule_alreadyRunning_skipsThenRuns() throws Exception {
        // given
        whileLockedElsewhere(() -> {
            givenSample();
            // when: 스케줄러가 두 번 이상 돌 시간을 준다
            Thread.sleep(2_500);
            // then
            assertThatThrownBy(() -> ingestService.runOnce()).isInstanceOf(IngestAlreadyRunningException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM batch_job_execution", Integer.class)).isZero();
        });
        waitUntil("SELECT count(*) FROM ingest_file WHERE status = 'COMPLETED'", 1);
    }

    private interface Work {
        void run() throws Exception;
    }

    private void whileLockedElsewhere(Work work) throws Exception {
        try (Connection other = dataSource.getConnection(); var statement = other.createStatement()) {
            statement.execute("SELECT pg_advisory_lock(" + LOCK_KEY + ")");
            try {
                work.run();
            } finally {
                statement.execute("SELECT pg_advisory_unlock(" + LOCK_KEY + ")");
            }
        }
    }

    private void waitUntil(String countSql, int expected) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (jdbc.queryForObject(countSql, Integer.class) != expected) {
            assertThat(Instant.now()).as("30초 안에 주기 적재가 끝나야 한다").isBefore(deadline);
            Thread.sleep(100);
        }
    }

    /** CSV를 먼저, .done을 나중에 둔다(§8.2 전달 순서) */
    private static void givenSample() throws IOException {
        Path inbox = Files.createDirectories(DATA_DIR.resolve("inbox/F01"));
        for (String suffix : new String[] {".csv", ".done"}) {
            String name = "F01_20261214090000_000001" + suffix;
            Files.copy(SAMPLE_DIR.resolve(name), inbox.resolve(name));
        }
    }

    private static Path createDataDir() {
        try {
            return Files.createTempDirectory("safeoo-schedule-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
