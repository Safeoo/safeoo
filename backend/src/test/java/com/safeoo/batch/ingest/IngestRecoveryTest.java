package com.safeoo.batch.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.FileSystemUtils;

import com.safeoo.service.ingest.IngestReprocessService;
import com.safeoo.service.ingest.IngestReprocessService.Result;
import com.safeoo.service.ingest.IngestService;
import com.safeoo.support.IngestInvariants;
import com.safeoo.support.IngestTestDb;

/**
 * 거래 적재 장애 복구 (⑪ 3-3, docs/RECOVERY_SCENARIOS.md RC-01~09, F02-06·F02-07). 실제 PostgreSQL.
 *
 * <p>합격 기준(§1): 장애가 나도 최종 결과가 장애 없는 실행과 같고, 어떤 행도 두 번 반영되지 않는다. 같은 입력을 장애 없이 처리한
 * 결과(기준 스냅샷)와 장애를 넣고 복구한 결과를 비교하고, 끝에 불변식(거래 합계 = 잔량, 음수 재고 0)을 본다.
 *
 * <p>장애는 DB 트리거로 넣는다(§1.2 "운영 코드에 테스트용 분기를 넣지 않는다"). chunk 크기 3이라 F01 샘플 8행은
 * chunk 1(T1~T3), chunk 2(T4~T6), chunk 3(T7~T8)로 나뉜다. 강제 종료는 실패한 실행을 "실행 중"으로 되돌려 흉내 낸다
 * (프로세스가 죽으면 Batch 실행·파일 상태가 갱신되지 못하고 그대로 남는다).
 */
@SpringBootTest(properties = "safeoo.ingest.chunk-size=3")
class IngestRecoveryTest {

    private static final Path SAMPLES = Path.of("../docs/samples/inbox");
    private static final Path DATA_DIR = createDataDir();
    private static final String F01 = "F01_20261214090000_000001";
    private static final String D01 = "D01_20261214100000_000001";
    private static final String RECEIPT = "F01-T000000101,MATERIAL_RECEIPT,2026-12-15T08:00:00+09:00,F01,MATERIAL,%s,%s-20261201-01,%s,KG,"
            + "SUPPLIER,S017,,2026-12-01,2027-06-01";

    @DynamicPropertySource
    static void dataDir(DynamicPropertyRegistry registry) {
        registry.add("safeoo.ingest.data-dir", DATA_DIR::toString);
    }

    @Autowired
    IngestService ingestService;
    @Autowired
    IngestReprocessService reprocessService;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    DataSource dataSource;

    IngestInvariants invariants;

    @BeforeEach
    void setUp() throws IOException {
        dropFaults();
        reset();
        invariants = new IngestInvariants(jdbc);
    }

    @AfterEach
    void tearDown() {
        dropFaults();
    }

    // --- RC-01·02·05: loadStep 중 장애 → 같은 fileId로 재시작 ---

    @Test
    @DisplayName("RC-01: loadStep 중간에 프로세스가 죽어도 다음 적재가 끊긴 실행을 정리하고 실패한 chunk부터 이어서 처리한다")
    void rc01_killedDuringLoad_resumesFromFailedChunk() throws Exception {
        Snapshot baseline = baseline(F01);

        givenSample("F01", F01);
        failOnTxn("F01-T000000005");
        ingestService.runOnce();
        long killed = lastExecutionId();
        simulateKill(killed);
        assertThat(fileStatus(F01)).isEqualTo("PROCESSING");
        assertThat(count("inventory_txn")).as("chunk 1만 커밋됨").isEqualTo(3);
        invariants.assertAll();

        dropFaults();
        ingestService.runOnce();

        assertThat(executionStatus(killed)).as("끊긴 실행은 실패로 정리").isEqualTo("FAILED");
        long restarted = lastExecutionId();
        assertThat(instanceOf(restarted)).as("같은 JobInstance로 재시작").isEqualTo(instanceOf(killed));
        assertThat(executionStatus(restarted)).isEqualTo("COMPLETED");
        assertThat(stepReadCount(restarted, "loadStep")).as("커밋한 chunk 다음부터 읽음").isEqualTo(5);
        assertThat(snapshot()).isEqualTo(baseline);
        assertThat(Files.exists(inbox("F01").resolve(F01 + ".csv"))).isFalse();
        invariants.assertAll();
    }

    @Test
    @DisplayName("RC-02: 거래 INSERT 뒤 잔량 갱신에서 DB 오류가 나면 chunk 전체가 롤백되고(거래만 남는 행 0) 재시작 결과는 기준과 같다")
    void rc02_balanceUpdateFails_chunkRolledBack() throws Exception {
        Snapshot baseline = baseline(F01);

        givenSample("F01", F01);
        failOnBalance(4);
        ingestService.runOnce();

        assertThat(fileStatus(F01)).isEqualTo("FAILED");
        assertThat(count("inventory_txn")).as("chunk 2의 거래까지 롤백").isEqualTo(3);
        invariants.assertAll();
        assertThat(Files.exists(inbox("F01").resolve(F01 + ".csv"))).as("재시작할 파일은 inbox에 남는다").isTrue();

        dropFaults();
        ingestService.runOnce();

        assertThat(snapshot()).isEqualTo(baseline);
        invariants.assertAll();
    }

    @Test
    @DisplayName("RC-05: 적재 중 DB 연결이 끊겨도(백엔드 강제 종료) Job은 실패로 끝나고, 연결이 돌아오면 재시작 결과가 기준과 같다")
    void rc05_dbConnectionLost_restartMatchesBaseline() throws Exception {
        Snapshot baseline = baseline(F01);

        givenSample("F01", F01);
        jdbc.execute("""
                CREATE FUNCTION rc_kill_backend() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN PERFORM pg_terminate_backend(pg_backend_pid()); RETURN NEW; END $$""");
        jdbc.execute("CREATE TRIGGER rc_fault BEFORE INSERT ON inventory_txn FOR EACH ROW "
                + "WHEN (NEW.source_txn_id = 'F01-T000000005') EXECUTE FUNCTION rc_kill_backend()");
        ingestService.runOnce();

        // 연결이 끊긴 chunk는 롤백을 확인하지 못해 Batch가 UNKNOWN으로 남긴다. 그대로는 재시작을 거부한다
        long lost = lastExecutionId();
        assertThat(executionStatus(lost)).isEqualTo("UNKNOWN");
        assertThat(fileStatus(F01)).isEqualTo("FAILED");
        assertThat(count("inventory_txn")).isEqualTo(3);
        invariants.assertAll();

        dropFaults();
        ingestService.runOnce();

        assertThat(executionStatus(lost)).as("UNKNOWN을 실패로 정리").isEqualTo("FAILED");
        assertThat(instanceOf(lastExecutionId())).isEqualTo(instanceOf(lost));
        assertThat(executionStatus(lastExecutionId())).isEqualTo("COMPLETED");
        assertThat(snapshot()).isEqualTo(baseline);
        invariants.assertAll();
    }

    // --- RC-03: finalizeStep 실패 → finalizeStep만 재시작 ---

    @Test
    @DisplayName("RC-03: finalizeStep이 실패하면 재시작 때 loadStep은 다시 돌지 않고 finalizeStep만 실행한다(거래 수 변화 0)")
    void rc03_finalizeFails_restartRunsFinalizeOnly() throws Exception {
        Snapshot baseline = baseline(F01);

        givenSample("F01", F01);
        jdbc.execute("CREATE TRIGGER rc_fault BEFORE UPDATE ON ingest_file FOR EACH ROW "
                + "WHEN (NEW.status IN ('COMPLETED', 'COMPLETED_WITH_ERRORS')) EXECUTE FUNCTION rc_raise()");
        ingestService.runOnce();
        long failed = lastExecutionId();

        assertThat(stepStatus(failed, "loadStep")).isEqualTo("COMPLETED");
        assertThat(stepStatus(failed, "finalizeStep")).isEqualTo("FAILED");
        assertThat(fileStatus(F01)).isEqualTo("FAILED");
        assertThat(count("inventory_txn")).isEqualTo(8);

        dropFaults();
        ingestService.runOnce();

        long restarted = lastExecutionId();
        assertThat(stepNames(restarted)).containsExactly("finalizeStep");
        assertThat(count("inventory_txn")).isEqualTo(8);
        assertThat(snapshot()).isEqualTo(baseline);
        invariants.assertAll();
    }

    // --- RC-04: 같은 파일을 처음부터 다시 실행 ---

    @Test
    @DisplayName("RC-04: 끝난 파일을 다시 넣으면 DUPLICATE_FILE로 등록하지 않고, 이름만 바꿔 넣어도 거래 멱등으로 재고 변화 0")
    void rc04_rerunSameFile_noChange() throws Exception {
        givenSample("F01", F01);
        ingestService.runOnce();
        Snapshot before = snapshot();

        givenSample("F01", F01);
        ingestService.runOnce();

        assertThat(snapshot()).isEqualTo(before);
        assertThat(Files.exists(DATA_DIR.resolve("rejected").resolve(F01 + ".csv"))).isTrue();

        givenFile("F01", "F01_20261214093000_000002", sampleBytes("F01", F01));
        ingestService.runOnce();

        assertThat(snapshot().txns()).isEqualTo(before.txns());
        assertThat(snapshot().balances()).isEqualTo(before.balances());
        assertThat(fileRow("F01_20261214093000_000002")).containsEntry("status", "COMPLETED")
                .containsEntry("ok_rows", 0).containsEntry("dup_rows", 8);
        invariants.assertAll();
    }

    // --- 자동 재시작 한도 ---

    @Test
    @DisplayName("같은 파일이 계속 실패하면 3번째 실행 뒤로는 자동으로 다시 돌리지 않는다(원인을 고친 뒤 운영자가 재시작)")
    void persistentFailure_stopsAfterMaxAttempts() throws Exception {
        givenSample("F01", F01);
        failOnTxn("F01-T000000005");

        for (int i = 0; i < 4; i++) {
            ingestService.runOnce();
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM batch_job_execution e JOIN batch_job_instance i "
                + "USING (job_instance_id) WHERE i.job_name = 'transactionIngestJob'", Integer.class)).isEqualTo(3);
        assertThat(fileStatus(F01)).isEqualTo("FAILED");
        assertThat(count("inventory_txn")).isEqualTo(3);
        invariants.assertAll();
    }

    // --- RC-06: 오류 행 재처리 ---

    @Test
    @DisplayName("RC-06: 미등록 코드 행은 마스터 보정 뒤 재처리하면 REPROCESSED·재고 1회 반영. 다시 재처리해도 1회. 여전히 틀린 행은 OPEN")
    void rc06_reprocessAfterMasterFix_appliedOnce() throws Exception {
        givenRows("F01", "F01_20261215090000_000001",
                RECEIPT.formatted("M0412", "M0412", "10"),
                RECEIPT.formatted("M9999", "M9999", "50").replace("T000000101", "T000000102"),
                RECEIPT.formatted("M0412", "M0412", "0").replace("T000000101", "T000000103"));
        ingestService.runOnce();
        assertThat(errorStatuses()).containsExactly("3:UNKNOWN_CODE:OPEN", "4:INVALID_QTY:OPEN");

        jdbc.update("INSERT INTO item (item_code, item_type, name, unit) VALUES ('M9999', 'MATERIAL', '보정 원재료', 'KG')");
        Result first = reprocessService.reprocess(null);

        assertThat(first).isEqualTo(new Result(2, 1, 1));
        assertThat(errorStatuses()).containsExactly("3:UNKNOWN_CODE:REPROCESSED", "4:INVALID_QTY:OPEN");
        assertThat(balance("F01", "M9999-20261201-01")).isEqualByComparingTo("50");
        assertThat(count("ingest_error")).as("재처리가 새 오류 행을 만들지 않음").isEqualTo(2);

        Result second = reprocessService.reprocess(null);

        assertThat(second).isEqualTo(new Result(1, 0, 1));
        assertThat(balance("F01", "M9999-20261201-01")).isEqualByComparingTo("50");
        assertThat(count("inventory_txn")).isEqualTo(2);
        invariants.assertAll();
    }

    @Test
    @DisplayName("RC-06: 재처리 행이 이미 원장에 있는 거래와 같으면 중복으로 보고 REPROCESSED로 닫는다(재고 변화 0)")
    void rc06_reprocessDuplicate_closedWithoutChange() throws Exception {
        givenRows("F01", "F01_20261215090000_000001", RECEIPT.formatted("M9999", "M9999", "50"));
        ingestService.runOnce();
        jdbc.update("INSERT INTO item (item_code, item_type, name, unit) VALUES ('M9999', 'MATERIAL', '보정 원재료', 'KG')");
        givenRows("F01", "F01_20261215100000_000002", RECEIPT.formatted("M9999", "M9999", "50"));
        ingestService.runOnce();
        assertThat(balance("F01", "M9999-20261201-01")).isEqualByComparingTo("50");

        Result result = reprocessService.reprocess(null);

        assertThat(result).isEqualTo(new Result(1, 1, 0));
        assertThat(errorStatuses()).containsExactly("2:UNKNOWN_CODE:REPROCESSED");
        assertThat(balance("F01", "M9999-20261201-01")).isEqualByComparingTo("50");
        invariants.assertAll();
    }

    @Test
    @DisplayName("RC-06: 재처리로 반영한 이동 출고·입고도 이동 상태(transfer)에 반영한다")
    void rc06_reprocessedTransfer_reconciled() throws Exception {
        String shipment = "SH-F01-20261215-0001";
        givenRows("F01", "F01_20261215090000_000001",
                RECEIPT.formatted("M9999", "M9999", "50"),
                "F01-T000000102,TRANSFER_OUT,2026-12-15T09:00:00+09:00,F01,MATERIAL,M9999,M9999-20261201-01,20,KG,"
                        + "SITE,D01," + shipment + ",,");
        givenRows("D01", "D01_20261215110000_000001",
                "D01-T000000101,TRANSFER_IN,2026-12-15T10:00:00+09:00,D01,MATERIAL,M9999,M9999-20261201-01,20,KG,"
                        + "SITE,F01," + shipment + ",,");
        ingestService.runOnce();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ingest_error WHERE status = 'OPEN'", Integer.class))
                .isEqualTo(3);
        assertThat(count("transfer")).isZero();

        jdbc.update("INSERT INTO item (item_code, item_type, name, unit) VALUES ('M9999', 'MATERIAL', '보정 원재료', 'KG')");
        Result result = reprocessService.reprocess(null);

        assertThat(result).isEqualTo(new Result(3, 3, 0));
        assertThat(jdbc.queryForMap("SELECT shipment_no, qty_out, qty_in, status FROM transfer"))
                .containsEntry("shipment_no", shipment)
                .containsEntry("status", "RECEIVED");
        assertThat(balance("F01", "M9999-20261201-01")).isEqualByComparingTo("30");
        assertThat(balance("D01", "M9999-20261201-01")).isEqualByComparingTo("20");
        invariants.assertAll();
    }

    // --- RC-07·09: 파일 도착 이상 ---

    @Test
    @DisplayName("RC-07: .done 없이 CSV만 오면 등록하지 않고, 나중에 .done이 오면 다음 스캔에서 정상 처리한다")
    void rc07_doneArrivesLater() throws Exception {
        Path dir = inbox("F01");
        Files.copy(SAMPLES.resolve("F01").resolve(F01 + ".csv"), dir.resolve(F01 + ".csv"));

        ingestService.runOnce();
        assertThat(count("ingest_file")).isZero();

        Files.copy(SAMPLES.resolve("F01").resolve(F01 + ".done"), dir.resolve(F01 + ".done"));
        ingestService.runOnce();

        assertThat(fileStatus(F01)).isEqualTo("COMPLETED");
        assertThat(count("inventory_txn")).isEqualTo(8);
        invariants.assertAll();
    }

    @Test
    @DisplayName("RC-09: 전송 중 잘린 파일은 REJECTED이고 적재하지 않는다. 새 이름으로 다시 보낸 정상 파일은 기준과 같게 적재된다")
    void rc09_truncatedThenResent() throws Exception {
        Snapshot baseline = baseline(F01);

        byte[] full = sampleBytes("F01", F01);
        String text = new String(full, StandardCharsets.UTF_8);
        byte[] truncated = String.join("\n", text.lines().limit(6).toList()).concat("\n").getBytes(StandardCharsets.UTF_8);
        givenFileWithDone("F01", F01, truncated, 8, sha256(full));
        ingestService.runOnce();

        assertThat(fileRow(F01)).containsEntry("status", "REJECTED");
        assertThat((String) fileRow(F01).get("message")).startsWith("ROW_COUNT_MISMATCH");
        assertThat(count("inventory_txn")).isZero();

        givenFile("F01", "F01_20261214091000_000001", full);
        ingestService.runOnce();

        assertThat(fileStatus("F01_20261214091000_000001")).isEqualTo("COMPLETED");
        assertThat(snapshot().txns()).isEqualTo(baseline.txns());
        assertThat(snapshot().balances()).isEqualTo(baseline.balances());
        invariants.assertAll();
    }

    @Test
    @DisplayName("앞 파일이 실패한 채로 뒤 파일이 오면 뒤 파일은 그대로 적재하고, 앞 파일은 다음 적재에서 재시작한다")
    void failedFileRestartedWithNextFiles() throws Exception {
        givenSample("F01", F01);
        failOnTxn("F01-T000000005");
        ingestService.runOnce();
        dropFaults();

        givenSample("D01", D01);
        ingestService.runOnce();

        // 생성 시각 순(F01 09:00 → D01 10:00)이라 재시작한 F01이 먼저 끝나고, D01의 이동 입고가 그 LOT을 찾는다
        assertThat(fileStatus(F01)).isEqualTo("COMPLETED");
        assertThat(fileStatus(D01)).isEqualTo("COMPLETED");
        assertThat(count("inventory_txn")).isEqualTo(12);
        invariants.assertAll();
    }

    // --- 결과 비교 (RECOVERY_SCENARIOS §1.1) ---

    record Snapshot(List<String> txns, String txnTotals, List<String> balances, List<String> files,
                    List<String> errors) {
    }

    private Snapshot snapshot() {
        return new Snapshot(
                jdbc.queryForList("SELECT s.site_code || ':' || t.source_txn_id || ':' || t.content_hash "
                        + "FROM inventory_txn t JOIN site s USING (site_id) ORDER BY 1", String.class),
                jdbc.queryForObject("SELECT count(*) || ':' || COALESCE(sum(qty_delta), 0) FROM inventory_txn", String.class),
                jdbc.queryForList("SELECT s.site_code || ':' || l.lot_no || ':' || b.qty FROM inventory_balance b "
                        + "JOIN site s USING (site_id) JOIN lot l USING (lot_id) ORDER BY 1", String.class),
                jdbc.queryForList("SELECT file_name || ':' || status || ':' || COALESCE(total_rows, -1) || ':' "
                        + "|| COALESCE(ok_rows, -1) || ':' || COALESCE(dup_rows, -1) || ':' || COALESCE(error_rows, -1) "
                        + "FROM ingest_file ORDER BY 1", String.class),
                jdbc.queryForList("SELECT error_code || ':' || count(*) FROM ingest_error GROUP BY error_code ORDER BY 1",
                        String.class));
    }

    /** 빈 DB에서 장애 없이 처리한 결과. 이 뒤에 DB와 폴더를 다시 비운다 */
    private Snapshot baseline(String fileName) throws Exception {
        givenSample(fileName.substring(0, 3), fileName);
        ingestService.runOnce();
        Snapshot baseline = snapshot();
        assertThat(baseline.txns()).isNotEmpty();
        reset();
        return baseline;
    }

    // --- 장애 주입 ---

    private void failOnTxn(String sourceTxnId) {
        jdbc.execute("CREATE TRIGGER rc_fault BEFORE INSERT ON inventory_txn FOR EACH ROW "
                + "WHEN (NEW.source_txn_id = '" + sourceTxnId + "') EXECUTE FUNCTION rc_raise()");
    }

    /** 잔량 갱신에서 실패: 거래 INSERT는 이미 끝난 뒤다 */
    private void failOnBalance(long fromTxnId) {
        jdbc.execute("CREATE TRIGGER rc_fault BEFORE INSERT OR UPDATE ON inventory_balance FOR EACH ROW "
                + "WHEN (NEW.last_txn_id >= " + fromTxnId + ") EXECUTE FUNCTION rc_raise()");
    }

    private void dropFaults() {
        for (String table : List.of("inventory_txn", "inventory_balance", "ingest_file")) {
            jdbc.execute("DROP TRIGGER IF EXISTS rc_fault ON " + table);
        }
        jdbc.execute("DROP FUNCTION IF EXISTS rc_kill_backend()");
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION rc_raise() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'RC 장애 주입: %', TG_TABLE_NAME; END $$""");
    }

    /** 프로세스가 죽은 것처럼: 실패로 끝난 실행·Step·파일을 실행 중으로 되돌린다 */
    private void simulateKill(long jobExecutionId) {
        jdbc.update("UPDATE batch_job_execution SET status = 'STARTED', exit_code = 'UNKNOWN', exit_message = '', "
                + "end_time = NULL WHERE job_execution_id = ?", jobExecutionId);
        jdbc.update("UPDATE batch_step_execution SET status = 'STARTED', exit_code = 'EXECUTING', end_time = NULL "
                + "WHERE job_execution_id = ? AND status = 'FAILED'", jobExecutionId);
        jdbc.update("UPDATE ingest_file SET status = 'PROCESSING', message = NULL WHERE job_execution_id = ?",
                jobExecutionId);
    }

    // --- 준비·조회 ---

    private void reset() throws IOException {
        IngestTestDb.resetWithTestMaster(jdbc, dataSource);
        FileSystemUtils.deleteRecursively(DATA_DIR);
        Files.createDirectories(DATA_DIR);
    }

    private long lastExecutionId() {
        return jdbc.queryForObject("SELECT max(e.job_execution_id) FROM batch_job_execution e "
                + "JOIN batch_job_instance i USING (job_instance_id) WHERE i.job_name = 'transactionIngestJob'", Long.class);
    }

    private long instanceOf(long jobExecutionId) {
        return jdbc.queryForObject("SELECT job_instance_id FROM batch_job_execution WHERE job_execution_id = ?",
                Long.class, jobExecutionId);
    }

    private String executionStatus(long jobExecutionId) {
        return jdbc.queryForObject("SELECT status FROM batch_job_execution WHERE job_execution_id = ?", String.class,
                jobExecutionId);
    }

    private List<String> stepNames(long jobExecutionId) {
        return jdbc.queryForList("SELECT step_name FROM batch_step_execution WHERE job_execution_id = ? "
                + "ORDER BY step_execution_id", String.class, jobExecutionId);
    }

    private String stepStatus(long jobExecutionId, String step) {
        return jdbc.queryForObject("SELECT status FROM batch_step_execution WHERE job_execution_id = ? AND step_name = ?",
                String.class, jobExecutionId, step);
    }

    private long stepReadCount(long jobExecutionId, String step) {
        return jdbc.queryForObject("SELECT read_count FROM batch_step_execution WHERE job_execution_id = ? "
                + "AND step_name = ?", Long.class, jobExecutionId, step);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private String fileStatus(String name) {
        return (String) fileRow(name).get("status");
    }

    private Map<String, Object> fileRow(String name) {
        return jdbc.queryForMap("SELECT * FROM ingest_file WHERE file_name = ?", name + ".csv");
    }

    private List<String> errorStatuses() {
        return jdbc.queryForList("SELECT line_no || ':' || error_code || ':' || status FROM ingest_error "
                + "ORDER BY line_no", String.class);
    }

    private BigDecimal balance(String site, String lotNo) {
        return jdbc.queryForObject("""
                SELECT b.qty FROM inventory_balance b
                JOIN site s ON s.site_id = b.site_id JOIN lot l ON l.lot_id = b.lot_id
                WHERE s.site_code = ? AND l.lot_no = ?""", BigDecimal.class, site, lotNo);
    }

    private static Path createDataDir() {
        try {
            return Files.createTempDirectory("safeoo-recovery-test");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path inbox(String site) throws IOException {
        return Files.createDirectories(DATA_DIR.resolve("inbox").resolve(site));
    }

    private static byte[] sampleBytes(String site, String name) throws IOException {
        return Files.readAllBytes(SAMPLES.resolve(site).resolve(name + ".csv"));
    }

    private void givenSample(String site, String name) throws IOException {
        Path target = inbox(site);
        for (String ext : List.of(".csv", ".done")) {
            Files.copy(SAMPLES.resolve(site).resolve(name + ext), target.resolve(name + ext),
                    StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void givenRows(String site, String name, String... rows) throws Exception {
        String csv = String.join(",", TxnRow.HEADER) + "\n" + String.join("\n", rows) + "\n";
        givenFile(site, name, csv.getBytes(StandardCharsets.UTF_8));
    }

    private void givenFile(String site, String name, byte[] csv) throws Exception {
        long rows = new String(csv, StandardCharsets.UTF_8).lines().count() - 1;
        givenFileWithDone(site, name, csv, rows, sha256(csv));
    }

    private void givenFileWithDone(String site, String name, byte[] csv, long rows, String sha256) throws IOException {
        Path dir = inbox(site);
        Files.write(dir.resolve(name + ".csv"), csv);
        Files.writeString(dir.resolve(name + ".done"),
                "{\"file\":\"" + name + ".csv\",\"rows\":" + rows + ",\"sha256\":\"" + sha256 + "\"}");
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
