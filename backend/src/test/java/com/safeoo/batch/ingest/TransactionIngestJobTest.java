package com.safeoo.batch.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.FileSystemUtils;

import com.safeoo.service.ingest.IngestService;
import com.safeoo.service.ingest.IngestService.RunResult;
import com.safeoo.dao.IngestTxnDao;
import com.safeoo.support.IngestInvariants;
import com.safeoo.support.IngestTestDb;

/**
 * 거래 파일 적재 통합 테스트 (F02-01~05, 실제 PostgreSQL). 입력은 docs/samples CSV를 그대로 쓴다.
 * chunk 크기를 3으로 줄여 파일 하나가 여러 chunk로 나뉘고, 한 chunk에 같은 LOT 거래가 여럿 들어가게 한다.
 * 기대 잔량은 명세 계약과 docs/samples/README.md에서 손으로 계산한 값이다.
 */
@SpringBootTest(properties = "safeoo.ingest.chunk-size=3")
@ExtendWith(OutputCaptureExtension.class)
class TransactionIngestJobTest {

    private static final Path SAMPLES = Path.of("../docs/samples");
    private static final Path DATA_DIR = createDataDir();
    private static final String F01 = "F01_20261214090000_000001";
    private static final String D01 = "D01_20261214100000_000001";
    private static final String F02_INVALID = "F02_20261214110000_000001";

    @DynamicPropertySource
    static void dataDir(DynamicPropertyRegistry registry) {
        registry.add("safeoo.ingest.data-dir", DATA_DIR::toString);
    }

    @Autowired
    IngestService ingestService;
    @Autowired
    IngestTxnDao txnDao;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    DataSource dataSource;

    IngestInvariants invariants;

    @BeforeEach
    void setUp() throws IOException {
        IngestTestDb.resetWithTestMaster(jdbc, dataSource);
        FileSystemUtils.deleteRecursively(DATA_DIR);
        Files.createDirectories(DATA_DIR);
        invariants = new IngestInvariants(jdbc);
    }

    @Nested
    class 정상_적재 {

        @Test
        @DisplayName("정상 샘플 두 파일이 원장과 재고에 반영되고 잔량이 손으로 계산한 값과 같다")
        void runOnce_validSamples_balancesMatchSpec() throws Exception {
            // given
            givenSample("inbox", "F01", F01);
            givenSample("inbox", "D01", D01);
            // when
            RunResult result = ingestService.runOnce();
            // then
            assertThat(result.scanStatus()).isEqualTo(BatchStatus.COMPLETED);
            assertThat(result.files()).extracting(IngestService.FileRun::status)
                    .containsExactly(BatchStatus.COMPLETED, BatchStatus.COMPLETED);
            assertThat(balance("F01", "M0412-20261120-01")).isEqualByComparingTo("750");
            assertThat(balance("F01", "M0101-20261201-01")).isEqualByComparingTo("397.5");
            assertThat(balance("F01", "P0123-20261214-01")).isEqualByComparingTo("150");
            assertThat(balance("D01", "P0123-20261214-01")).isEqualByComparingTo("105");
            assertThat(fileRow(F01)).containsEntry("status", "COMPLETED")
                    .containsEntry("total_rows", 8).containsEntry("ok_rows", 8)
                    .containsEntry("dup_rows", 0).containsEntry("error_rows", 0);
            assertThat(fileRow(D01)).containsEntry("status", "COMPLETED").containsEntry("ok_rows", 4);
            invariants.assertAll();
        }

        @Test
        @DisplayName("처리한 파일은 archive/{처리일}/로 옮기고 inbox에 남기지 않는다")
        void runOnce_completed_movesToArchive() throws Exception {
            // given
            givenSample("inbox", "F01", F01);
            // when
            ingestService.runOnce();
            // then
            Path archive = DATA_DIR.resolve("archive").resolve(today());
            assertThat(archive.resolve(F01 + ".csv")).exists();
            assertThat(archive.resolve(F01 + ".done")).exists();
            assertThat(DATA_DIR.resolve("inbox/F01/" + F01 + ".csv")).doesNotExist();
        }

        @Test
        @DisplayName("LOT는 입고·생산 거래의 사업장과 날짜로 한 번만 만들어진다")
        void runOnce_validSamples_lotsCreatedOnce() throws Exception {
            // given
            givenSample("inbox", "F01", F01);
            givenSample("inbox", "D01", D01);
            // when
            ingestService.runOnce();
            // then
            assertThat(jdbc.queryForList("SELECT lot_no FROM lot ORDER BY lot_no", String.class))
                    .containsExactly("M0101-20261201-01", "M0412-20261120-01", "P0123-20261214-01");
            assertThat(jdbc.queryForMap("""
                    SELECT s.site_code, l.mfg_date, l.expiry_date FROM lot l JOIN site s ON s.site_id = l.origin_site_id
                    WHERE l.lot_no = 'P0123-20261214-01'"""))
                    .containsEntry("site_code", "F01")
                    .containsEntry("mfg_date", java.sql.Date.valueOf("2026-12-14"))
                    .containsEntry("expiry_date", java.sql.Date.valueOf("2027-06-12"));
        }

        @Test
        @DisplayName("CSV 적재가 생산번호의 원재료 소비와 완제품 생산을 LOT 계보로 연결한다")
        void runOnce_productionRows_createGenealogyAcrossChunks() throws Exception {
            givenSample("inbox", "F01", F01);

            ingestService.runOnce();

            assertThat(jdbc.queryForList("""
                    SELECT m.lot_no AS material_lot, p.lot_no AS product_lot, g.production_no, g.qty_used
                    FROM lot_genealogy g
                    JOIN lot m ON m.lot_id = g.material_lot_id
                    JOIN lot p ON p.lot_id = g.product_lot_id
                    ORDER BY m.lot_no
                    """)).containsExactly(
                    Map.of("material_lot", "M0101-20261201-01", "product_lot", "P0123-20261214-01",
                            "production_no", "PR-F01-20261214-001", "qty_used", new BigDecimal("100.000")),
                    Map.of("material_lot", "M0412-20261120-01", "product_lot", "P0123-20261214-01",
                            "production_no", "PR-F01-20261214-001", "qty_used", new BigDecimal("250.000")));
        }

        @Test
        @DisplayName("음수 재고로 거부된 생산 소비와 중복 재전달은 LOT 계보에 반영하지 않는다")
        void runOnce_rejectedAndDuplicateProductionRows_doNotChangeGenealogy() throws Exception {
            String original = Files.readString(SAMPLES.resolve("inbox/F01/" + F01 + ".csv"));
            String invalid = original.replace(",250.000,KG,,,PR-F01-20261214-001",
                    ",1250.000,KG,,,PR-F01-20261214-001");
            givenFile("F01", F01, invalid.getBytes(StandardCharsets.UTF_8));

            ingestService.runOnce();

            assertThat(jdbc.queryForList("SELECT error_code FROM ingest_error", String.class))
                    .containsExactly("NEGATIVE_STOCK");
            assertThat(jdbc.queryForList("""
                    SELECT m.lot_no FROM lot_genealogy g JOIN lot m ON m.lot_id = g.material_lot_id
                    """, String.class)).containsExactly("M0101-20261201-01");
            assertThat(jdbc.queryForObject("SELECT qty_used FROM lot_genealogy", BigDecimal.class))
                    .isEqualByComparingTo("100");

            givenFile("F01", "F01_20261214093000_000002", invalid.getBytes(StandardCharsets.UTF_8));
            ingestService.runOnce();

            assertThat(jdbc.queryForObject("SELECT count(*) FROM lot_genealogy", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT qty_used FROM lot_genealogy", BigDecimal.class))
                    .isEqualByComparingTo("100");
            invariants.assertAll();
        }
    }

    @Nested
    class 처리_순서 {

        private static final String LOT = "P0123-20261214-01";

        @Test
        @DisplayName("먼저 만들어진 파일부터 적재해 site_id가 작은 사업장의 이동 입고도 LOT을 찾는다")
        void runOnce_earlierFileFromLargerSiteId_processedFirst() throws Exception {
            // given: F02가 생산·출고하고(09시), site_id가 더 작은 F01이 받는다(10시)
            givenProducedAndShipped("F02", "F01", "F02_20261214090000_000001");
            givenReceived("F01", "F02", "F01_20261214100000_000001");
            // when
            ingestService.runOnce();
            // then
            assertThat(jdbc.queryForList("SELECT error_code FROM ingest_error", String.class)).isEmpty();
            assertThat(balance("F02", LOT)).isEqualByComparingTo("0");
            assertThat(balance("F01", LOT)).isEqualByComparingTo("100");
            invariants.assertAll();
        }

        @Test
        @DisplayName("생성 시각이 같으면 공장(F01)을 물류센터(D01)보다 먼저 적재한다")
        void runOnce_sameCreatedAt_factoryFirst() throws Exception {
            // given: 시뮬레이터는 하루치 F01·D01 파일에 같은 시각을 쓴다
            givenProducedAndShipped("F01", "D01", "F01_20261214180000_000001");
            givenReceived("D01", "F01", "D01_20261214180000_000001");
            // when
            ingestService.runOnce();
            // then
            assertThat(jdbc.queryForList("SELECT error_code FROM ingest_error", String.class)).isEmpty();
            assertThat(balance("D01", LOT)).isEqualByComparingTo("100");
            invariants.assertAll();
        }

        private void givenProducedAndShipped(String from, String to, String name) throws Exception {
            givenRows(from, name,
                    from + "-T000000001,PRODUCTION_OUTPUT,2026-12-14T08:00:00+09:00," + from + ",PRODUCT,P0123," + LOT
                            + ",100,EA,,,PR-" + from + "-20261214-001,2026-12-14,2027-06-12",
                    from + "-T000000002,TRANSFER_OUT,2026-12-14T08:30:00+09:00," + from + ",PRODUCT,P0123," + LOT
                            + ",100,EA,SITE," + to + ",SH-" + from + "-20261214-0001,,");
        }

        private void givenReceived(String site, String from, String name) throws Exception {
            givenRows(site, name,
                    site + "-T000000001,TRANSFER_IN,2026-12-14T09:30:00+09:00," + site + ",PRODUCT,P0123," + LOT
                            + ",100,EA,SITE," + from + ",SH-" + from + "-20261214-0001,,");
        }
    }

    @Nested
    class 멱등 {

        @Test
        @DisplayName("같은 파일을 다시 받으면 DUPLICATE_FILE로 등록하지 않고 재고도 그대로다 (F02-01)")
        void runOnce_sameFileTwice_appliedOnce(CapturedOutput output) throws Exception {
            // given
            givenSample("inbox", "F01", F01);
            ingestService.runOnce();
            Map<String, BigDecimal> before = balances();
            givenSample("inbox", "F01", F01);
            // when
            RunResult second = ingestService.runOnce();
            // then
            assertThat(second.files()).isEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM ingest_file", Integer.class)).isEqualTo(1);
            assertThat(balances()).isEqualTo(before);
            assertThat(DATA_DIR.resolve("rejected/" + F01 + ".csv")).exists();
            // 운영 화면에 남지 않는 거부라 로그에 기존 기록과 조치가 있어야 원인을 찾을 수 있다
            assertThat(rejectionLog(output, F01)).contains("DUPLICATE_FILE", "상태=COMPLETED", "docker compose down -v");
            invariants.assertAll();
        }

        @Test
        @DisplayName("같은 거래를 다른 파일로 다시 받아도 재고는 한 번만 반영되고 중복으로 센다 (F02-03)")
        void runOnce_sameTxnsInNewFile_countedAsDuplicates() throws Exception {
            // given
            givenSample("inbox", "F01", F01);
            ingestService.runOnce();
            Map<String, BigDecimal> before = balances();
            String resent = "F01_20261214093000_000002";
            givenFile("F01", resent, Files.readAllBytes(SAMPLES.resolve("inbox/F01/" + F01 + ".csv")));
            // when
            ingestService.runOnce();
            // then
            assertThat(fileRow(resent)).containsEntry("status", "COMPLETED")
                    .containsEntry("ok_rows", 0).containsEntry("dup_rows", 8);
            assertThat(balances()).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory_txn", Integer.class)).isEqualTo(8);
            invariants.assertAll();
        }

        @Test
        @DisplayName("청크 내부와 재전달 파일에서 내용이 다른 거래를 격리하고 새 LOT를 만들지 않는다")
        void runOnce_conflictingPayloads_areQuarantinedBeforeLotCreation() throws Exception {
            String original = Files.readAllLines(SAMPLES.resolve("inbox/F01/" + F01 + ".csv")).get(1);
            String changed = original.replace("M0412-20261120-01", "M0412-20261120-02");
            givenRows("F01", F01, original, original, changed);
            ingestService.runOnce();

            assertThat(fileRow(F01)).containsEntry("ok_rows", 1)
                    .containsEntry("dup_rows", 1).containsEntry("error_rows", 1);
            String resent = "F01_20261214093000_000002";
            givenRows("F01", resent, original, changed);
            ingestService.runOnce();

            assertThat(fileRow(resent)).containsEntry("ok_rows", 0)
                    .containsEntry("dup_rows", 1).containsEntry("error_rows", 1);
            assertThat(jdbc.queryForList("SELECT error_code FROM ingest_error ORDER BY error_id", String.class))
                    .containsExactly("TXN_CONFLICT", "TXN_CONFLICT");
            assertThat(jdbc.queryForList("SELECT lot_no FROM lot", String.class))
                    .containsExactly("M0412-20261120-01");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_txn", Integer.class)).isEqualTo(1);
            assertThat(balance("F01", "M0412-20261120-01")).isEqualByComparingTo("1000");
            invariants.assertAll();
        }

        @Test
        @DisplayName("같은 이름에 다른 내용이 오면 FILE_CONFLICT로 등록하지 않는다 (F02-01)")
        void runOnce_sameNameDifferentContent_fileConflict() throws Exception {
            // given
            givenSample("inbox", "F01", F01);
            ingestService.runOnce();
            Map<String, BigDecimal> before = balances();
            String changed = Files.readString(SAMPLES.resolve("inbox/F01/" + F01 + ".csv")).replace("1000.000", "999");
            givenFile("F01", F01, changed.getBytes(StandardCharsets.UTF_8));
            // when
            RunResult second = ingestService.runOnce();
            // then
            assertThat(second.files()).isEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM ingest_file", Integer.class)).isEqualTo(1);
            assertThat(balances()).isEqualTo(before);
        }
    }

    @Nested
    class 파일_거부 {

        @Test
        @DisplayName(".done이 없는 파일은 아직 쓰는 중으로 보고 등록하지 않는다")
        void runOnce_noDone_notRegistered() throws Exception {
            // given
            givenSample("inbox", "F01", F01);
            Files.delete(DATA_DIR.resolve("inbox/F01/" + F01 + ".done"));
            // when
            ingestService.runOnce();
            // then
            assertThat(jdbc.queryForObject("SELECT count(*) FROM ingest_file", Integer.class)).isZero();
            assertThat(DATA_DIR.resolve("inbox/F01/" + F01 + ".csv")).exists();
        }

        @Test
        @DisplayName("헤더·행 수·해시·파일명이 계약과 다르면 REJECTED로 남기고 적재하지 않는다")
        void runOnce_contractViolations_rejected() throws Exception {
            // given
            byte[] sample = Files.readAllBytes(SAMPLES.resolve("inbox/F01/" + F01 + ".csv"));
            String text = new String(sample, StandardCharsets.UTF_8);
            givenFile("F01", "F01_20261214090000_000002", text.replace("txn_id,", "id,").getBytes(StandardCharsets.UTF_8));
            givenFileWithDone("F01", "F01_20261214090000_000003", sample, 7, sha256(sample));
            givenFileWithDone("F01", "F01_20261214090000_000004", sample, 8, "0".repeat(64));
            givenFile("D01", "F01_20261214090000_000005", sample);   // F01 파일을 D01 폴더에
            // when
            RunResult result = ingestService.runOnce();
            // then
            assertThat(result.files()).isEmpty();
            assertThat(jdbc.queryForList("SELECT file_name, message FROM ingest_file WHERE status = 'REJECTED'")
                    .stream().collect(Collectors.toMap(r -> (String) r.get("file_name"),
                            r -> ((String) r.get("message")).split(":")[0])))
                    .containsExactlyInAnyOrderEntriesOf(Map.of(
                            "F01_20261214090000_000002.csv", "HEADER_INVALID",
                            "F01_20261214090000_000003.csv", "ROW_COUNT_MISMATCH",
                            "F01_20261214090000_000004.csv", "HASH_MISMATCH",
                            "F01_20261214090000_000005.csv", "FILE_NAME_INVALID"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory_txn", Integer.class)).isZero();
            try (Stream<Path> rejected = Files.list(DATA_DIR.resolve("rejected"))) {
                assertThat(rejected).hasSize(8);   // CSV와 .done 4쌍
            }
        }

        @Test
        @DisplayName("거부 로그에 기대값과 실제값, 조치, 옮긴 폴더를 남긴다")
        void runOnce_contractViolations_logsCauseAndAction(CapturedOutput output) throws Exception {
            // given
            byte[] sample = Files.readAllBytes(SAMPLES.resolve("inbox/F01/" + F01 + ".csv"));
            givenFileWithDone("F01", "F01_20261214090000_000003", sample, 7, sha256(sample));
            givenFileWithDone("F01", "F01_20261214090000_000004", sample, 8, "0".repeat(64));
            byte[] bom = ("﻿" + new String(sample, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
            givenFile("F01", "F01_20261214090000_000005", bom);
            // when
            ingestService.runOnce();
            // then: 샘플은 데이터 8행, .done에는 7행·0으로 채운 해시를 적었다
            assertThat(rejectionLog(output, "F01_20261214090000_000003"))
                    .contains("ROW_COUNT_MISMATCH", ".done rows=7, 실제 8", "시뮬레이터로 다시 생성");
            assertThat(rejectionLog(output, "F01_20261214090000_000004"))
                    .contains("HASH_MISMATCH", ".done 000000000000", "실제 " + sha256(sample).substring(0, 12));
            assertThat(rejectionLog(output, "F01_20261214090000_000005")).contains("HEADER_INVALID", "BOM");
            assertThat(rejectionLog(output, "F01_20261214090000_000003"))
                    .contains("파일 위치: " + DATA_DIR.resolve("rejected").toAbsolutePath().normalize());
        }

        @Test
        @DisplayName("사업장 마스터 없이 파일을 넣으면 거부하고 마스터부터 등록하라고 로그에 남긴다")
        void runOnce_noSiteMaster_logsMasterSeedAction(CapturedOutput output) throws Exception {
            // given: 마스터 등록 단계를 빠뜨린 경우
            jdbc.execute("DELETE FROM site");
            givenSample("inbox", "F01", F01);
            // when
            ingestService.runOnce();
            // then
            assertThat(jdbc.queryForObject("SELECT message FROM ingest_file", String.class))
                    .startsWith("FILE_NAME_INVALID: 미등록 사업장: F01 (등록된 사업장 0곳)");
            assertThat(rejectionLog(output, F01)).contains("site 테이블이 비어", "master_seed.sql");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory_txn", Integer.class)).isZero();
        }
    }

    @Nested
    class 행_오류 {

        @Test
        @DisplayName("수량 0 이하·EA 소수·단위 불일치 행은 격리하고 원장과 잔량에 반영하지 않는다")
        void runOnce_invalidQtyOrUnit_notApplied() throws Exception {
            // given: 정상 입고 100 KG 뒤에 잘못된 폐기 4건
            String disposal = ",DISPOSAL,2026-12-14T09:00:00+09:00,F01,MATERIAL,M0412,M0412-20261120-01,";
            givenRows("F01", "F01_20261214090000_000001",
                    "F01-T000000001,MATERIAL_RECEIPT,2026-12-14T08:00:00+09:00,F01,MATERIAL,M0412,M0412-20261120-01,"
                            + "100,KG,SUPPLIER,S017,,2026-11-20,2027-05-19",
                    "F01-T000000002" + disposal + "0,KG,,,,,",
                    "F01-T000000003" + disposal + "-10,KG,,,,,",
                    "F01-T000000004" + disposal + "1.5,EA,,,,,",
                    "F01-T000000005" + disposal + "2,EA,,,,,");
            // when
            ingestService.runOnce();
            // then
            assertThat(jdbc.queryForList("SELECT error_code FROM ingest_error ORDER BY line_no", String.class))
                    .containsExactly("INVALID_QTY", "INVALID_QTY", "INVALID_QTY", "UNIT_MISMATCH");
            assertThat(jdbc.queryForList("SELECT source_txn_id FROM inventory_txn", String.class))
                    .containsExactly("F01-T000000001");
            assertThat(balance("F01", "M0412-20261120-01")).isEqualByComparingTo("100");
            invariants.assertAll();
        }

        @Test
        @DisplayName("오류 행은 줄 번호·원문·코드로 격리하고 나머지 행은 계속 적재한다 (F02-02, F02-05)")
        void runOnce_invalidSample_isolatesRowsAndContinues() throws Exception {
            // given
            givenSample("invalid", "F02", F02_INVALID);
            // when
            RunResult result = ingestService.runOnce();
            // then
            assertThat(result.files()).extracting(IngestService.FileRun::status).containsExactly(BatchStatus.COMPLETED);
            Map<Integer, String> errors = jdbc.queryForList(
                            "SELECT line_no, error_code FROM ingest_error ORDER BY line_no").stream()
                    .collect(Collectors.toMap(r -> (Integer) r.get("line_no"), r -> (String) r.get("error_code")));
            // 기대 오류 코드는 PROJECT_SPEC §8.2·§12.3 기준
            assertThat(errors).containsAllEntriesOf(Map.of(
                    2, "MISSING_FIELD", 3, "INVALID_FORMAT", 4, "UNSUPPORTED_TYPE", 5, "SITE_MISMATCH",
                    7, "UNKNOWN_CODE", 13, "UNIT_MISMATCH", 11, "INVALID_QTY", 12, "INVALID_QTY",
                    16, "NEGATIVE_STOCK", 17, "TXN_CONFLICT"));
            assertThat(jdbc.queryForObject("SELECT raw_line FROM ingest_error WHERE line_no = 4", String.class))
                    .startsWith("F02-T000000003,STOCK_ADJUST,");
            // 15줄(정상 입고)은 앞 줄들의 오류와 상관없이 적재된다
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM inventory_txn WHERE source_txn_id = 'F02-T000000014'", Integer.class))
                    .isEqualTo(1);
            Map<String, Object> file = fileRow(F02_INVALID);
            assertThat(file).containsEntry("status", "COMPLETED_WITH_ERRORS").containsEntry("total_rows", 16);
            assertThat((Integer) file.get("ok_rows") + (Integer) file.get("dup_rows") + (Integer) file.get("error_rows"))
                    .isEqualTo(16);
            assertThat(file.get("error_rows")).isEqualTo(errors.size());
            invariants.assertTxnParentsExist();
            invariants.assertLedgerEqualsBalance();
            invariants.assertNoNegativeStock();
        }
    }

    @Test
    @DisplayName("현재 잔량보다 큰 출고는 격리하고 같은 청크의 후속 정상 거래는 반영한다")
    void runOnce_negativeStockRow_isQuarantinedWithoutBlockingLaterValidRow() throws Exception {
        givenRows("F01", F01,
                "F01-T000000001,MATERIAL_RECEIPT,2026-12-14T08:00:00+09:00,F01,MATERIAL,M0412,M0412-20261120-01,10,KG,SUPPLIER,S017,,2026-11-20,2027-05-19",
                "F01-T000000002,DISPOSAL,2026-12-14T08:01:00+09:00,F01,MATERIAL,M0412,M0412-20261120-01,11,KG,,,,,",
                "F01-T000000003,DISPOSAL,2026-12-14T08:02:00+09:00,F01,MATERIAL,M0412,M0412-20261120-01,10,KG,,,,,");

        ingestService.runOnce();

        assertThat(jdbc.queryForList("SELECT error_code FROM ingest_error ORDER BY line_no", String.class))
                .containsExactly("NEGATIVE_STOCK");
        assertThat(jdbc.queryForList("SELECT source_txn_id FROM inventory_txn ORDER BY source_txn_id", String.class))
                .containsExactly("F01-T000000001", "F01-T000000003");
        assertThat(balance("F01", "M0412-20261120-01")).isEqualByComparingTo("0");
        invariants.assertNoNegativeStock();
        invariants.assertLedgerEqualsBalance();
    }

    @Test
    @DisplayName("거부된 이동 입고를 잔량에 더하지 않아 후속 납품의 음수 재고를 격리한다")
    void runOnce_rejectedTransferIn_doesNotFundLaterDelivery() throws Exception {
        jdbc.update("""
                INSERT INTO transfer (shipment_no, from_site_id, to_site_id, lot_id, status)
                SELECT 'SH-F01-20261214-0001', f.site_id, d.site_id, 999, 'IN_TRANSIT'
                FROM site f CROSS JOIN site d WHERE f.site_code = 'F01' AND d.site_code = 'D01'
                """);
        givenRows("F01", F01,
                "F01-T000000001,PRODUCTION_OUTPUT,2026-12-14T08:00:00+09:00,F01,PRODUCT,P0123,P0123-20261214-01,5,EA,,,PR-F01-20261214-001,2026-12-14,2027-06-12",
                "F01-T000000002,TRANSFER_IN,2026-12-14T08:01:00+09:00,F01,PRODUCT,P0123,P0123-20261214-01,5,EA,SITE,D01,SH-F01-20261214-0001,,",
                "F01-T000000003,DELIVERY,2026-12-14T08:02:00+09:00,F01,PRODUCT,P0123,P0123-20261214-01,10,EA,CUSTOMER,C0042,,,");

        ingestService.runOnce();

        assertThat(jdbc.queryForList("SELECT error_code FROM ingest_error ORDER BY line_no", String.class))
                .containsExactly("INVALID_FORMAT", "NEGATIVE_STOCK");
        assertThat(jdbc.queryForList("SELECT source_txn_id FROM inventory_txn", String.class))
                .containsExactly("F01-T000000001");
        assertThat(balance("F01", "P0123-20261214-01")).isEqualByComparingTo("5");
        invariants.assertNoNegativeStock();
        invariants.assertLedgerEqualsBalance();
    }

    @Test
    @DisplayName("지연 파일이 완료되면 순번 누락을 해소하고 최고 순번을 유지한다")
    void runOnce_lateFile_closesSequenceGap() throws Exception {
        String original = Files.readAllLines(SAMPLES.resolve("inbox/F01/" + F01 + ".csv")).get(1);
        givenRows("F01", F01, original);
        ingestService.runOnce();

        givenRows("F01", "F01_20261216100000_000003",
                original.replace("F01-T000000001", "F01-T000000003").replace("2026-12-14", "2026-12-16"));
        ingestService.runOnce();
        assertThat(jdbc.queryForMap("SELECT last_seq, missing_seq FROM site_feed_status"))
                .containsEntry("last_seq", 3).containsEntry("missing_seq", "2");

        givenRows("F01", "F01_20261215100000_000002",
                original.replace("F01-T000000001", "F01-T000000002").replace("2026-12-14", "2026-12-15"));
        ingestService.runOnce();
        assertThat(jdbc.queryForMap("SELECT last_seq, missing_seq FROM site_feed_status"))
                .containsEntry("last_seq", 3).containsEntry("missing_seq", null);
        assertThat(jdbc.queryForObject("SELECT last_txn_at::date FROM site_feed_status", java.sql.Date.class))
                .isEqualTo(java.sql.Date.valueOf("2026-12-16"));
        invariants.assertAll();
    }

    @Test
    @DisplayName("출고 뒤 수량이 다른 입고를 같은 이동 번호의 MISMATCH로 기록한다")
    void runOnce_transferQuantityMismatch_isRecorded() throws Exception {
        givenSample("inbox", "F01", F01);
        ingestService.runOnce();
        assertThat(jdbc.queryForMap("SELECT status FROM transfer")).containsEntry("status", "OVERDUE");

        String received = Files.readString(SAMPLES.resolve("inbox/D01/" + D01 + ".csv"))
                .replace(",300,EA,SITE,F01,", ",299,EA,SITE,F01,");
        givenFile("D01", D01, received.getBytes(StandardCharsets.UTF_8));
        ingestService.runOnce();

        var transfer = jdbc.queryForMap("SELECT shipment_no, qty_out, qty_in, status FROM transfer");
        assertThat(transfer).containsEntry("shipment_no", "SH-F01-20261214-0001")
                .containsEntry("status", "MISMATCH");
        assertThat((BigDecimal) transfer.get("qty_out")).isEqualByComparingTo("300");
        assertThat((BigDecimal) transfer.get("qty_in")).isEqualByComparingTo("299");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ingest_error", Integer.class)).isZero();
        invariants.assertAll();
    }

    @Test
    @DisplayName("원장 거래로 이동을 재구성하고 48시간 경계 초과 때만 OVERDUE로 바꾼다")
    void reconcileTransfers_backfillsAndMarksOverdueAfter48Hours() throws Exception {
        givenSample("inbox", "F01", F01);
        ingestService.runOnce();
        jdbc.update("DELETE FROM transfer");
        LocalDateTime outAt = LocalDateTime.of(2026, 12, 20, 10, 0);
        jdbc.update("UPDATE inventory_txn SET occurred_at = ? WHERE txn_type = 'TRANSFER_OUT'", outAt);
        long fileId = jdbc.queryForObject("SELECT file_id FROM inventory_txn WHERE txn_type = 'TRANSFER_OUT'", Long.class);

        txnDao.reconcileTransfers(outAt.plusHours(48), List.of(fileId));
        assertThat(jdbc.queryForMap("SELECT status, qty_out FROM transfer"))
                .containsEntry("status", "IN_TRANSIT");
        assertThat(jdbc.queryForObject("SELECT qty_out FROM transfer", BigDecimal.class))
                .isEqualByComparingTo("300");

        assertThat(txnDao.reconcileTransfers(outAt.plusHours(48))).isZero();
        assertThat(txnDao.reconcileTransfers(outAt.plusHours(48).plusNanos(1_000))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM transfer", String.class)).isEqualTo("OVERDUE");
        assertThat(txnDao.reconcileTransfers(outAt.plusHours(49), List.of(fileId))).isZero();
        invariants.assertAll();
    }

    @Test
    @DisplayName("새 파일이 없는 스캔도 48시간을 넘긴 이동만 OVERDUE로 갱신한다")
    void runOnce_withoutNewFile_marksOnlyDueTransfer() throws Exception {
        givenSample("inbox", "F01", F01);
        ingestService.runOnce();
        jdbc.update("UPDATE transfer SET status = 'IN_TRANSIT'");

        RunResult result = ingestService.runOnce();

        assertThat(result.files()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT status FROM transfer", String.class)).isEqualTo("OVERDUE");
        assertThat(txnDao.reconcileTransfers(LocalDateTime.now())).isZero();
        invariants.assertAll();
    }

    // --- 도우미 ---

    private static Path createDataDir() {
        try {
            return Files.createTempDirectory("safeoo-ingest-test");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String today() {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).format(DateTimeFormatter.BASIC_ISO_DATE);
    }

    private void givenSample(String group, String site, String name) throws IOException {
        Path target = Files.createDirectories(DATA_DIR.resolve("inbox").resolve(site));
        for (String ext : List.of(".csv", ".done")) {
            Files.copy(SAMPLES.resolve(group).resolve(site).resolve(name + ext), target.resolve(name + ext),
                    StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void givenRows(String folder, String name, String... rows) throws Exception {
        String csv = String.join(",", TxnRow.HEADER) + "\n" + String.join("\n", rows) + "\n";
        givenFile(folder, name, csv.getBytes(StandardCharsets.UTF_8));
    }

    /** 내용에 맞는 .done을 만들어 둔다 */
    private void givenFile(String folder, String name, byte[] csv) throws Exception {
        long rows = new String(csv, StandardCharsets.UTF_8).lines().count() - 1;
        givenFileWithDone(folder, name, csv, rows, sha256(csv));
    }

    private void givenFileWithDone(String folder, String name, byte[] csv, long rows, String sha256) throws IOException {
        Path dir = Files.createDirectories(DATA_DIR.resolve("inbox").resolve(folder));
        Files.write(dir.resolve(name + ".csv"), csv);
        Files.writeString(dir.resolve(name + ".done"),
                "{\"file\":\"" + name + ".csv\",\"rows\":" + rows + ",\"sha256\":\"" + sha256 + "\"}");
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private BigDecimal balance(String site, String lotNo) {
        return jdbc.queryForObject("""
                SELECT b.qty FROM inventory_balance b
                JOIN site s ON s.site_id = b.site_id JOIN lot l ON l.lot_id = b.lot_id
                WHERE s.site_code = ? AND l.lot_no = ?""", BigDecimal.class, site, lotNo);
    }

    private Map<String, BigDecimal> balances() {
        return jdbc.queryForList("""
                        SELECT s.site_code || ':' || l.lot_no AS k, b.qty FROM inventory_balance b
                        JOIN site s ON s.site_id = b.site_id JOIN lot l ON l.lot_id = b.lot_id""").stream()
                .collect(Collectors.toMap(r -> (String) r.get("k"), r -> (BigDecimal) r.get("qty")));
    }

    private Map<String, Object> fileRow(String name) {
        return jdbc.queryForMap("SELECT * FROM ingest_file WHERE file_name = ?", name + ".csv");
    }

    /** 이 파일의 마지막 거부 로그 한 줄. 없으면 빈 문자열 */
    private static String rejectionLog(CapturedOutput output, String fileName) {
        return output.getAll().lines()
                .filter(line -> line.contains(fileName) && (line.contains("파일 거부") || line.contains("파일 미등록")))
                .reduce((first, last) -> last)
                .orElse("");
    }
}
