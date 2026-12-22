package com.safeoo.controller.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.util.FileSystemUtils;

import com.jayway.jsonpath.JsonPath;
import com.safeoo.config.TransactionIngestJobConfig;
import com.safeoo.service.ingest.IngestService;
import com.safeoo.support.IngestTestDb;

/**
 * 운영 조회 API 통합 테스트 (F07-02, 실제 PostgreSQL). 이력은 손으로 넣지 않고 실제 적재 Job을 돌려 만든다.
 * 정상 샘플 F01은 8행, 오류 샘플 F02는 16행(단독으로 적재하면 정상 3, 중복 0, 오류 13)이다.
 * chunk를 3으로 줄여 파일 하나가 여러 chunk로 나뉘게 한다(재시작 테스트가 중간 chunk에서 실패시킨다).
 */
@SpringBootTest(properties = "safeoo.ingest.chunk-size=3")
@AutoConfigureMockMvc
class OpsHistoryApiTest {

    private static final Path SAMPLES = Path.of("../docs/samples");
    private static final Path DATA_DIR = createDataDir();
    private static final String F01 = "F01_20261214090000_000001";
    private static final String F02_INVALID = "F02_20261214110000_000001";

    @DynamicPropertySource
    static void dataDir(DynamicPropertyRegistry registry) {
        registry.add("safeoo.ingest.data-dir", DATA_DIR::toString);
    }

    @Autowired
    MockMvc mockMvc;
    @Autowired
    IngestService ingestService;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    DataSource dataSource;
    @Autowired
    JobOperator jobOperator;
    @Autowired
    @Qualifier("transactionIngestJob")
    Job transactionIngestJob;

    @BeforeEach
    void setUp() throws IOException {
        IngestTestDb.resetWithTestMaster(jdbc, dataSource);
        FileSystemUtils.deleteRecursively(DATA_DIR);
        Files.createDirectories(DATA_DIR);
    }

    @Test
    @DisplayName("실행 이력은 최근 실행부터 건수·처리량·파일을 보여준다")
    void jobs_afterIngest_listsRecentRuns() throws Exception {
        // given
        givenSample("F01", F01);
        givenSample("F02", F02_INVALID);
        // when
        ingestService.runOnce();
        // then: 스캔 1회 + 파일 2개. 파일은 생성 시각 순으로 처리하므로 F02가 가장 최근이다
        getOk("/api/ops/jobs")
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.content[*].jobName",
                        contains("transactionIngestJob", "transactionIngestJob", "fileScanJob")))
                .andExpect(jsonPath("$.content[0].fileName", containsString(F02_INVALID)))
                .andExpect(jsonPath("$.content[0].readCount").value(16))
                .andExpect(jsonPath("$.content[1].readCount").value(8))
                .andExpect(jsonPath("$.content[1].rowsPerSecond").isNumber())
                .andExpect(jsonPath("$.content[1].failureReason", nullValue()))
                .andExpect(jsonPath("$.content[1].startedAt", containsString("+09:00")))
                .andExpect(jsonPath("$.dataAsOf", containsString("+09:00")));
        getOk("/api/ops/jobs?name=fileScanJob").andExpect(jsonPath("$.total").value(1));
        getOk("/api/ops/jobs?page=1&size=2")
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.content", hasSize(1)));
    }

    @Test
    @DisplayName("실패한 실행은 목록·상세·파일에 실패 원인을 보여준다")
    void jobs_failedRun_showsFailureReason() throws Exception {
        // given: 원장 INSERT에서 DB 오류가 나게 한다
        givenSample("F01", F01);
        jdbc.execute("ALTER TABLE inventory_txn ADD CONSTRAINT ck_fail_for_test CHECK (false) NOT VALID");
        // when
        try {
            ingestService.runOnce();
        } finally {
            jdbc.execute("ALTER TABLE inventory_txn DROP CONSTRAINT ck_fail_for_test");
        }
        // then
        long executionId = jdbc.queryForObject("SELECT job_execution_id FROM ingest_file", Long.class);
        getOk("/api/ops/jobs?name=transactionIngestJob")
                .andExpect(jsonPath("$.content[0].status").value("FAILED"))
                .andExpect(jsonPath("$.content[0].failureReason", containsString("ck_fail_for_test")));
        getOk("/api/ops/jobs/" + executionId)
                .andExpect(jsonPath("$.job.executionId").value(executionId))
                .andExpect(jsonPath("$.steps", hasSize(1)))
                .andExpect(jsonPath("$.steps[0].stepName").value("loadStep"))
                .andExpect(jsonPath("$.steps[0].status").value("FAILED"));
        getOk("/api/ops/files?status=FAILED")
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.content[0].message", containsString("ck_fail_for_test")));
    }

    @Test
    @DisplayName("실행 → 파일 → 오류 행으로 좁혀 볼 수 있다")
    void drillDown_jobToFileToErrors() throws Exception {
        // given: F01을 먼저 적재하면 F02의 미등록 LOT 행이 정상이 되므로 F02만 넣는다
        givenSample("F02", F02_INVALID);
        // when
        ingestService.runOnce();
        // then: 실행의 skip 수에는 Writer가 격리한 행이 빠지고, 파일 누적 오류는 13이다
        getOk("/api/ops/jobs?name=transactionIngestJob")
                .andExpect(jsonPath("$.content[0].skipCount").value(13 - writerIsolatedRows()))
                .andExpect(jsonPath("$.content[0].fileErrorRows").value(13));
        Map<String, Object> file = jdbc.queryForMap(
                "SELECT file_id, job_execution_id FROM ingest_file WHERE file_name LIKE 'F02%'");
        getOk("/api/ops/files?jobExecutionId=" + file.get("job_execution_id"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.content[0].siteCode").value("F02"))
                .andExpect(jsonPath("$.content[0].status").value("COMPLETED_WITH_ERRORS"))
                .andExpect(jsonPath("$.content[0].totalRows").value(16))
                .andExpect(jsonPath("$.content[0].okRows").value(3))
                .andExpect(jsonPath("$.content[0].dupRows").value(0))
                .andExpect(jsonPath("$.content[0].errorRows").value(13));
        getOk("/api/ops/files/" + file.get("file_id")).andExpect(jsonPath("$.errorRows").value(13));
        String body = getOk("/api/ops/errors?status=OPEN&fileId=" + file.get("file_id"))
                .andExpect(jsonPath("$.total").value(13))
                .andExpect(jsonPath("$.content[0].errorCode").isNotEmpty())
                .andExpect(jsonPath("$.content[0].rawLine").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        List<Integer> lines = JsonPath.read(body, "$.content[*].lineNo");
        assertThat(lines).hasSize(13).isSorted();
        getOk("/api/ops/errors?status=IGNORED").andExpect(jsonPath("$.total").value(0));
    }

    @Test
    @DisplayName("재시작한 파일은 마지막 실행뿐 아니라 앞선 실행에서도 찾을 수 있다")
    void files_byEarlierExecution_found() throws Exception {
        // given: ingest_file에는 마지막 실행 번호만 남는다
        givenSample("F01", F01);
        ingestService.runOnce();
        long earlier = jdbc.queryForObject("SELECT job_execution_id FROM ingest_file", Long.class);
        jdbc.update("UPDATE ingest_file SET job_execution_id = ?", earlier + 100);
        // when / then
        getOk("/api/ops/files?jobExecutionId=" + earlier).andExpect(jsonPath("$.total").value(1));
    }

    @Test
    @DisplayName("재시작하면 skip 수는 실행별로 나뉘고, 파일 누적 오류는 두 실행에 같게 보인다")
    void jobs_restartedFile_separatesRunSkipsFromFileErrors() throws Exception {
        // given: F02의 15번째 줄(F02-T000000014, 5번째 chunk)에서 원장 INSERT가 실패하게 한다.
        //        앞 4개 chunk는 커밋되어 첫 실행의 skip과 오류 행이 남는다
        givenSample("F02", F02_INVALID);
        jdbc.execute("ALTER TABLE inventory_txn ADD CONSTRAINT ck_fail_for_test "
                + "CHECK (source_txn_id <> 'F02-T000000014') NOT VALID");
        try {
            ingestService.runOnce();
        } finally {
            jdbc.execute("ALTER TABLE inventory_txn DROP CONSTRAINT ck_fail_for_test");
        }
        long fileId = jdbc.queryForObject("SELECT file_id FROM ingest_file", Long.class);
        assertThat(jdbc.queryForObject("SELECT status FROM ingest_file", String.class)).isEqualTo("FAILED");

        // when: 같은 파라미터로 다시 실행하면 실패한 실행을 이어서 재시작한다
        var params = new JobParametersBuilder()
                .addLong(TransactionIngestJobConfig.FILE_ID, fileId).toJobParameters();
        assertThat(jobOperator.start(transactionIngestJob, params).getStatus()).isEqualTo(BatchStatus.COMPLETED);

        // then
        String body = getOk("/api/ops/jobs?name=transactionIngestJob")
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[*].status", contains("COMPLETED", "FAILED")))
                .andReturn().getResponse().getContentAsString();
        List<Integer> skips = JsonPath.read(body, "$.content[*].skipCount");
        List<Integer> fileErrors = JsonPath.read(body, "$.content[*].fileErrorRows");
        int errorRows = jdbc.queryForObject("SELECT count(*) FROM ingest_error WHERE file_id = ?", Integer.class, fileId);
        // 파일 누적 오류는 실행마다 같은 값(파일 전체)이다
        assertThat(fileErrors).containsExactly(errorRows, errorRows);
        // 첫 실행이 커밋한 chunk의 skip은 첫 실행에만 센다. 두 실행의 skip을 더하면 Writer 격리 행을 뺀 파일 전체와 같다(중복 없음)
        assertThat(skips.get(1)).isPositive();
        assertThat(skips.get(0) + skips.get(1)).isEqualTo(errorRows - writerIsolatedRows());
    }

    @ParameterizedTest
    @CsvSource({"/api/ops/jobs?size=201, size", "/api/ops/jobs?page=-1, page", "/api/ops/files?status=NOPE, status",
            "/api/ops/errors?fileId=abc, fileId", "/api/ops/jobs/abc, executionId"})
    @DisplayName("조회 조건이 잘못되면 어떤 값인지 400으로 알린다")
    void invalidParameter_returns400(String path, String field) throws Exception {
        getAsAdmin(path)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value(field));
    }

    @Test
    @DisplayName("없는 실행·파일은 404, 빈 목록은 200이다")
    void missing_returns404_emptyListReturns200() throws Exception {
        getAsAdmin("/api/ops/jobs/999999")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        getAsAdmin("/api/ops/files/999999")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        getOk("/api/ops/jobs").andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.content", hasSize(0)));
    }

    /** Writer가 직접 격리한 거래(미등록 LOT·음수 잔량·내용 충돌). Batch skip에는 포함되지 않는다 */
    private int writerIsolatedRows() {
        return jdbc.queryForObject("""
                SELECT count(*) FROM ingest_error
                WHERE message LIKE '미등록 LOT:%' OR error_code IN ('NEGATIVE_STOCK', 'TXN_CONFLICT')
                """, Integer.class);
    }

    private ResultActions getOk(String path) throws Exception {
        return getAsAdmin(path).andExpect(status().isOk());
    }

    private ResultActions getAsAdmin(String path) throws Exception {
        return mockMvc.perform(get(path).with(user("admin").roles("ADMIN")));
    }

    private static void givenSample(String site, String name) throws IOException {
        Path inbox = Files.createDirectories(DATA_DIR.resolve("inbox").resolve(site));
        try (var files = Files.walk(SAMPLES)) {
            for (Path file : files.filter(p -> p.getFileName().toString().startsWith(name)).toList()) {
                Files.copy(file, inbox.resolve(file.getFileName().toString()));
            }
        }
    }

    private static Path createDataDir() {
        try {
            return Files.createTempDirectory("safeoo-ops-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
