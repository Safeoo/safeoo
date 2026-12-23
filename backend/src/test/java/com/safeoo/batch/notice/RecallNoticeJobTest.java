package com.safeoo.batch.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.client.ResourceAccessException;

import com.safeoo.ai.MatchResult;
import com.safeoo.ai.MatchResult.AiCandidate;
import com.safeoo.ai.MatchResult.Attempt;
import com.safeoo.ai.NoticeMatcher;
import com.safeoo.ai.NoticeSummarizer;
import com.safeoo.ai.SummaryResult;
import com.safeoo.domain.notice.NoticeSummary;
import com.safeoo.domain.notice.NoticeSummary.HazardType;
import com.safeoo.domain.notice.NoticeSummary.Severity;
import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.service.notice.RecallNoticeService;
import com.safeoo.service.notice.RecallNoticeService.AlreadyRunningException;
import com.safeoo.service.notice.i0490.I0490Client;
import com.safeoo.service.notice.i0490.I0490Fixtures;
import com.safeoo.service.notice.i0490.I0490Page;
import com.safeoo.service.notice.i0490.I0490Row;
/**
 * recallNoticeJob 통합 테스트 (실제 PostgreSQL). 장애 복구 시나리오 RC-11~16, RC-21~24, RC-26
 * (docs/RECOVERY_SCENARIOS.md)를 확인한다. I0490과 LLM은 가짜 구현으로 바꾸고, 입력은 실제 응답 fixture 5건을 쓴다.
 *
 * <p>fixture 5건 중 규칙 매칭되는 것: 3000238495(바코드 8809292031349), 3000238380(바코드는 없는 품목이라
 * 품목제조보고번호 2022044234212로). 나머지 3건은 매칭 없음.
 */
@SpringBootTest
class RecallNoticeJobTest {

    private static final LocalDate RUN_DATE = LocalDate.of(2026, 12, 16);
    private static final String BARCODE_SEQ = "3000238495";
    private static final String REPORT_NO_SEQ = "3000238380";

    @Autowired
    RecallNoticeService service;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    FakeI0490Client i0490;

    @Autowired
    FakeSummarizer summarizer;

    @Autowired
    FakeMatcher matcher;

    @Autowired
    DataSource dataSource;

    @Value("${safeoo.report.dir}")
    String reportDir;

    List<I0490Row> rows;

    @TestConfiguration
    static class Fakes {

        @Bean
        @Primary
        FakeI0490Client fakeI0490Client() {
            return new FakeI0490Client();
        }

        @Bean
        @Primary
        FakeSummarizer fakeSummarizer() {
            return new FakeSummarizer();
        }

        @Bean
        @Primary
        FakeMatcher fakeMatcher() {
            return new FakeMatcher();
        }
    }

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE recall_notice, match_candidate, ai_call_log, item, report RESTART IDENTITY CASCADE");
        FileSystemUtils.deleteRecursively(Path.of(reportDir).toFile());
        jdbc.execute("TRUNCATE batch_step_execution_context, batch_step_execution, batch_job_execution_context, "
                + "batch_job_execution_params, batch_job_execution, batch_job_instance CASCADE");
        jdbc.update("INSERT INTO item (item_code, item_type, name, unit, barcode, report_no) VALUES "
                + "('P-BAR', 'PRODUCT', '바코드 품목', 'EA', '8809292031349', NULL), "
                + "('P-RPT', 'PRODUCT', '보고번호 품목', 'EA', '0000000000000', '2022044234212'), "
                + "('P-AI', 'PRODUCT', '양념 돼지갈비 1kg', 'EA', NULL, NULL)");
        rows = I0490Fixtures.rows("page_ok_sample");
        i0490.reset(rows);
        summarizer.reset();
        matcher.reset();
    }

    @Test
    @DisplayName("정상: 공고 저장 → 규칙 후보 → 요약 저장, 호출마다 ai_call_log")
    void normalRun() throws Exception {
        JobExecution run = service.run(RUN_DATE);

        assertThat(run.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(count("recall_notice")).isEqualTo(5);
        assertThat(jdbc.queryForList("SELECT n.rtrvldsuse_seq || ':' || c.method FROM match_candidate c "
                + "JOIN recall_notice n USING (notice_id) ORDER BY 1", String.class))
                .containsExactly(REPORT_NO_SEQ + ":RULE_REPORT_NO", BARCODE_SEQ + ":RULE_BARCODE");
        assertThat(matchStatuses()).containsEntry(BARCODE_SEQ, "RULE_MATCHED")
                .containsEntry(REPORT_NO_SEQ, "RULE_MATCHED")
                .containsEntry("3000238597", "UNPROCESSED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recall_notice WHERE ai_status = 'SUCCESS' "
                + "AND ai_summary ->> 'hazardType' = '미생물'", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_call_log WHERE status = 'SUCCESS' "
                + "AND purpose = 'AI_SUM' AND request_json ->> 'PRDTNM' IS NOT NULL", Integer.class)).isEqualTo(5);
        assertThat(summarizer.calls).hasSize(5);
    }

    @Test
    @DisplayName("RC-15: 완료한 날짜를 다시 돌려도 공고·후보·요약이 늘지 않고 LLM도 다시 부르지 않는다")
    void rerunCompletedDate() throws Exception {
        service.run(RUN_DATE);
        Snapshot before = snapshot();

        JobExecution again = service.run(RUN_DATE);

        assertThat(again.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(snapshot()).isEqualTo(before);
        assertThat(summarizer.calls).hasSize(5);
        assertThat(count("ai_call_log")).isEqualTo(5);
    }

    @Test
    @DisplayName("F05-01: 내용이 바뀐 공고만 last_changed_at이 바뀌고 다시 요약한다")
    void changedNotice() throws Exception {
        service.run(RUN_DATE);
        Map<String, Object> before = jdbc.queryForMap(
                "SELECT last_changed_at, content_hash FROM recall_notice WHERE rtrvldsuse_seq = ?", BARCODE_SEQ);
        String untouchedBefore = lastChangedAt("3000238597");

        rows = replace(rows, BARCODE_SEQ, r -> withReason(r, r.rtrvlprvns() + " (정정)"));
        i0490.reset(rows);
        JobExecution run = service.run(RUN_DATE.plusDays(1));

        assertThat(run.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        Map<String, Object> after = jdbc.queryForMap(
                "SELECT last_changed_at, content_hash FROM recall_notice WHERE rtrvldsuse_seq = ?", BARCODE_SEQ);
        assertThat(after.get("content_hash")).isNotEqualTo(before.get("content_hash"));
        assertThat(after.get("last_changed_at")).isNotEqualTo(before.get("last_changed_at"));
        assertThat(lastChangedAt("3000238597")).isEqualTo(untouchedBefore);
        assertThat(count("recall_notice")).isEqualTo(5);
        assertThat(count("match_candidate")).isEqualTo(2);
        assertThat(summarizer.calls).hasSize(6).endsWith(BARCODE_SEQ);
    }

    @Test
    @DisplayName("RC-11·16: I0490 오류 코드면 Job 실패, 공고 변화 0. 같은 runDate로 재시작하면 같은 JobInstance로 완료")
    void apiErrorThenRestart() throws Exception {
        for (String code : List.of("INFO-300", "ERROR-500", "INFO-700")) {
            i0490.next(() -> new I0490Page(code, "오류", null, List.of()));
            JobExecution failed = service.run(RUN_DATE);

            assertThat(failed.getStatus()).as(code).isEqualTo(BatchStatus.FAILED);
            assertThat(failed.getExitStatus().getExitDescription()).contains(code);
            assertThat(count("recall_notice")).isZero();
            assertThat(summarizer.calls).isEmpty();
        }

        JobExecution restarted = service.run(RUN_DATE);

        assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batch_job_instance", Integer.class)).isEqualTo(1);
        assertThat(count("recall_notice")).isEqualTo(5);
    }

    @Test
    @DisplayName("RC-12: 연결 실패·타임아웃도 RC-11과 같다")
    void connectionFailureThenRestart() throws Exception {
        i0490.next(() -> {
            throw new ResourceAccessException("Read timed out");
        });
        assertThat(service.run(RUN_DATE).getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(count("recall_notice")).isZero();

        assertThat(service.run(RUN_DATE).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(count("recall_notice")).isEqualTo(5);
    }

    @Test
    @DisplayName("RC-13: INFO-200(변경분 없음)은 실패가 아니다")
    void noData() throws Exception {
        i0490.next(() -> I0490Fixtures.page("info_200_no_data"));

        JobExecution run = service.run(RUN_DATE);

        assertThat(run.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(count("recall_notice")).isZero();
    }

    @Test
    @DisplayName("RC-14: 저장 도중 DB 오류면 앞서 저장한 공고까지 롤백되고, 재시작 결과는 장애 없는 실행과 같다")
    void upsertFailureRollsBackAll() throws Exception {
        service.run(RUN_DATE);
        Snapshot baseline = snapshot();
        reset();

        // 마지막 공고의 등급명이 칼럼 길이(30)를 넘어 4건을 넣은 뒤 INSERT가 실패한다
        List<I0490Row> broken = replace(rows, rows.get(4).rtrvldsuseSeq(), r -> withGrade(r, "가".repeat(31)));
        i0490.next(() -> new I0490Page(I0490Page.OK, "정상", 5, broken));
        assertThat(service.run(RUN_DATE).getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(count("recall_notice")).isZero();

        assertThat(service.run(RUN_DATE).getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(snapshot()).isEqualTo(baseline);
    }

    @Test
    @DisplayName("RC-21·22: 요약 실패한 공고만 AI_FAILED, 나머지는 저장되고 Job은 완료. 다음 실행에서 실패한 것만 다시 요약")
    void summaryFailureIsIsolated() throws Exception {
        summarizer.failing.add(BARCODE_SEQ);

        JobExecution run = service.run(RUN_DATE);

        assertThat(run.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        Map<String, Object> failed = jdbc.queryForMap(
                "SELECT ai_status, ai_retry, ai_summary FROM recall_notice WHERE rtrvldsuse_seq = ?", BARCODE_SEQ);
        assertThat(failed).containsEntry("ai_status", "AI_FAILED").containsEntry("ai_retry", 1);
        assertThat(failed.get("ai_summary")).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recall_notice WHERE ai_status = 'SUCCESS'", Integer.class))
                .isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_call_log WHERE status = 'FAILED'", Integer.class))
                .isEqualTo(1);

        summarizer.failing.clear();
        service.run(RUN_DATE);

        assertThat(summarizer.calls).hasSize(6).endsWith(BARCODE_SEQ);
        assertThat(jdbc.queryForObject("SELECT ai_status FROM recall_notice WHERE rtrvldsuse_seq = ?",
                String.class, BARCODE_SEQ)).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("RC-23: 3번 연속 실패하면 MANUAL_REQUIRED, 그 뒤로는 LLM을 부르지 않는다")
    void manualRequiredAfterThreeFailures() throws Exception {
        summarizer.failing.add(BARCODE_SEQ);

        for (int i = 1; i <= 3; i++) {
            service.run(RUN_DATE);
        }
        assertThat(jdbc.queryForMap("SELECT ai_status, ai_retry FROM recall_notice WHERE rtrvldsuse_seq = ?",
                BARCODE_SEQ)).containsEntry("ai_status", "MANUAL_REQUIRED").containsEntry("ai_retry", 3);
        long callsForNotice = summarizer.calls.stream().filter(BARCODE_SEQ::equals).count();
        assertThat(callsForNotice).isEqualTo(3);

        service.run(RUN_DATE);

        assertThat(summarizer.calls.stream().filter(BARCODE_SEQ::equals).count()).isEqualTo(3);
    }

    @Test
    @DisplayName("RC-26: AI 꺼짐이면 LLM 호출·호출 로그 0, 규칙 후보는 그대로 만들어진다")
    void aiDisabled() throws Exception {
        summarizer.disabled = true;

        JobExecution run = service.run(RUN_DATE);

        assertThat(run.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(count("ai_call_log")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recall_notice WHERE ai_status IS NULL", Integer.class))
                .isEqualTo(5);
        assertThat(count("match_candidate")).isEqualTo(2);
    }

    @Test
    @DisplayName("F06-02: 규칙 매칭이 안 된 공고만 AI 매칭. 후보가 있으면 AI_CANDIDATES(PENDING 후보), 없으면 NO_MATCH")
    void aiMatch() throws Exception {
        matcher.enabled = true;
        matcher.candidates.put("3000238597", List.of("P-AI"));

        JobExecution run = service.run(RUN_DATE);

        assertThat(run.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(matcher.calls).containsExactlyInAnyOrder("3000238597", "3000238270", "3000238196")
                .doesNotContain(BARCODE_SEQ, REPORT_NO_SEQ);
        assertThat(matcher.summaries).allMatch("요약"::equals);
        assertThat(matchStatuses()).containsEntry("3000238597", "AI_CANDIDATES")
                .containsEntry("3000238270", "NO_MATCH")
                .containsEntry(BARCODE_SEQ, "RULE_MATCHED");
        assertThat(jdbc.queryForMap("SELECT c.method, c.status, c.confidence, c.evidence FROM match_candidate c "
                + "JOIN recall_notice n USING (notice_id) WHERE n.rtrvldsuse_seq = '3000238597'"))
                .containsEntry("method", "AI").containsEntry("status", "PENDING")
                .containsEntry("confidence", new BigDecimal("0.800"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_call_log WHERE purpose = 'AI_MATCH' "
                + "AND tool_calls IS NOT NULL", Integer.class)).isEqualTo(3);

        service.run(RUN_DATE);

        assertThat(matcher.calls).hasSize(3);
    }

    @Test
    @DisplayName("RC-24: 매칭이 실패하면 AI_FAILED·후보 0, 3번째 실패면 MANUAL_REQUIRED 후 다시 부르지 않는다")
    void aiMatchFailures() throws Exception {
        matcher.enabled = true;
        matcher.failing.add("3000238597");

        service.run(RUN_DATE);

        assertThat(matchStatuses()).containsEntry("3000238597", "AI_FAILED");
        assertThat(count("match_candidate")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_call_log WHERE purpose = 'AI_MATCH' "
                + "AND status = 'RETRY'", Integer.class)).isEqualTo(1);

        service.run(RUN_DATE);
        service.run(RUN_DATE);
        assertThat(matchStatuses()).containsEntry("3000238597", "MANUAL_REQUIRED");

        service.run(RUN_DATE);

        assertThat(matcher.calls.stream().filter("3000238597"::equals).count()).isEqualTo(3);
    }

    @Test
    @DisplayName("공고 내용이 바뀌면 AI 매칭 실패 횟수를 처음부터 센다")
    void aiMatchFailuresResetOnChange() throws Exception {
        matcher.enabled = true;
        matcher.failing.add("3000238597");
        service.run(RUN_DATE);
        service.run(RUN_DATE);

        rows = replace(rows, "3000238597", r -> withReason(r, r.rtrvlprvns() + " (정정)"));
        i0490.reset(rows);
        service.run(RUN_DATE.plusDays(1));

        assertThat(matchStatuses()).containsEntry("3000238597", "AI_FAILED");
    }

    @Test
    @DisplayName("공고 내용이 바뀌면 이전 내용의 미검토 규칙·AI 후보는 지우고 다시 매칭한다. 검토된 후보와 수동 후보는 남긴다")
    void changedNoticeDropsStaleMachineCandidates() throws Exception {
        // given: 1회차 = 규칙 후보 2건(바코드·보고번호), AI 후보 1건
        matcher.enabled = true;
        matcher.candidates.put("3000238597", List.of("P-AI"));
        service.run(RUN_DATE);
        jdbc.update("UPDATE match_candidate SET status = 'ACCEPTED', reviewed_at = LOCALTIMESTAMP WHERE notice_id = "
                + "(SELECT notice_id FROM recall_notice WHERE rtrvldsuse_seq = ?)", REPORT_NO_SEQ);
        jdbc.update("INSERT INTO match_candidate (notice_id, item_id, method, status) VALUES ("
                + "(SELECT notice_id FROM recall_notice WHERE rtrvldsuse_seq = '3000238597'), "
                + "(SELECT item_id FROM item WHERE item_code = 'P-BAR'), 'MANUAL', 'PENDING')");

        // when: 세 공고 내용이 바뀐다. 바코드 공고는 바코드가 빠져 규칙에 안 걸리고, AI는 이번엔 후보를 못 찾는다
        rows = replace(rows, "3000238597", r -> withReason(r, r.rtrvlprvns() + " (정정)"));
        rows = replace(rows, REPORT_NO_SEQ, r -> withReason(r, r.rtrvlprvns() + " (정정)"));
        rows = replace(rows, BARCODE_SEQ, r -> withBarcode(r, "미표시"));
        i0490.reset(rows);
        matcher.candidates.clear();
        JobExecution run = service.run(RUN_DATE.plusDays(1));

        // then
        assertThat(run.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(candidates("3000238597")).containsExactly("P-BAR:MANUAL:PENDING");
        assertThat(candidates(REPORT_NO_SEQ)).containsExactly("P-RPT:RULE_REPORT_NO:ACCEPTED");
        assertThat(candidates(BARCODE_SEQ)).isEmpty();
        assertThat(matchStatuses()).containsEntry("3000238597", "NO_MATCH")
                .containsEntry(REPORT_NO_SEQ, "RULE_MATCHED")
                .containsEntry(BARCODE_SEQ, "NO_MATCH");
        assertThat(count("match_candidate")).isEqualTo(2);
    }

    // --- F09-01 위험 브리핑 PDF (pdfReportStep) ---

    @Test
    @DisplayName("F09-01: 수집 Job 마지막에 그날 브리핑 PDF를 만들고 report에 성공으로 남긴다. 요약 실패 공고는 '요약 실패-원문 참조'")
    void pdfReport_generated() throws Exception {
        summarizer.failing.add("3000238597");

        JobExecution run = service.run(RUN_DATE);

        assertThat(run.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(stepNames(run)).endsWith("aiMatchStep", "pdfReportStep");
        Map<String, Object> report = jdbc.queryForMap("SELECT report_type, report_date::text AS d, file_path, status, "
                + "job_execution_id FROM report");
        assertThat(report).containsEntry("report_type", "RISK_BRIEF").containsEntry("d", "2026-12-16")
                .containsEntry("file_path", "2026/20261216_risk_brief.pdf").containsEntry("status", "SUCCESS")
                .containsEntry("job_execution_id", run.getId());
        String text = pdfText(Path.of(reportDir, "2026", "20261216_risk_brief.pdf"));
        assertThat(text).contains("일일 위험 브리핑 · 2026-12-16", "요약 실패-원문 참조", "규칙 일치");
        assertThat(text.replaceAll("\\s+", " ")).contains("신규 공고 5");
    }

    @Test
    @DisplayName("RC-15·F09: 완료한 날짜를 다시 돌리면 같은 보고서 행·파일을 덮어쓴다(행 증가 0)")
    void pdfReport_rerunOverwrites() throws Exception {
        service.run(RUN_DATE);
        String firstCreated = jdbc.queryForObject("SELECT created_at::text FROM report", String.class);

        JobExecution again = service.run(RUN_DATE);

        assertThat(again.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(count("report")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT job_execution_id FROM report", Long.class)).isEqualTo(again.getId());
        assertThat(jdbc.queryForObject("SELECT created_at::text FROM report", String.class)).isNotEqualTo(firstCreated);
        try (var files = Files.list(Path.of(reportDir, "2026"))) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactly("20261216_risk_brief.pdf");
        }
    }

    @Test
    @DisplayName("PDF를 만들다 실패하면 보고서는 FAILED, Job은 FAILED. 같은 날짜로 재시작하면 pdfReportStep만 다시 돌아 성공한다")
    void pdfReport_failureThenRestartOnlyPdfStep() throws Exception {
        // 연도 폴더 자리에 파일이 있어 PDF를 쓸 수 없다(디스크·권한 장애 대신)
        Files.createDirectories(Path.of(reportDir));
        Path blocker = Files.writeString(Path.of(reportDir, "2026"), "not a directory");

        JobExecution failed = service.run(RUN_DATE);

        assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(stepStatus(failed, "aiSummaryStep")).isEqualTo(BatchStatus.COMPLETED);
        assertThat(stepStatus(failed, "pdfReportStep")).isEqualTo(BatchStatus.FAILED);
        assertThat(jdbc.queryForObject("SELECT status FROM report", String.class)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT file_path FROM report", String.class)).isNull();
        Snapshot before = snapshot();

        Files.delete(blocker);
        JobExecution restarted = service.run(RUN_DATE);

        assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(restarted.getJobInstanceId()).isEqualTo(failed.getJobInstanceId());
        assertThat(stepNames(restarted)).containsExactly("pdfReportStep");
        assertThat(snapshot()).isEqualTo(before);
        assertThat(summarizer.calls).hasSize(5);
        assertThat(jdbc.queryForObject("SELECT status FROM report", String.class)).isEqualTo("SUCCESS");
        assertThat(Files.isRegularFile(Path.of(reportDir, "2026", "20261216_risk_brief.pdf"))).isTrue();
    }

    @Test
    @DisplayName("공고 수집이 이미 돌고 있으면(잠금) 새 실행은 바로 AlreadyRunningException이고 실행 이력도 남기지 않는다")
    void alreadyRunning_rejected() throws Exception {
        try (Connection other = dataSource.getConnection(); Statement st = other.createStatement()) {
            st.execute("SELECT pg_advisory_lock(5200051)");

            assertThatThrownBy(() -> service.run(RUN_DATE)).isInstanceOf(AlreadyRunningException.class);
            assertThat(count("batch_job_execution")).isZero();

            st.execute("SELECT pg_advisory_unlock(5200051)");
        }
        assertThat(service.run(RUN_DATE).getStatus()).isEqualTo(BatchStatus.COMPLETED);
    }

    private static List<String> stepNames(JobExecution execution) {
        return execution.getStepExecutions().stream().map(StepExecution::getStepName).toList();
    }

    private static BatchStatus stepStatus(JobExecution execution, String step) {
        return execution.getStepExecutions().stream().filter(s -> s.getStepName().equals(step)).findFirst()
                .orElseThrow().getStatus();
    }

    private static String pdfText(Path pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            return new PDFTextStripper().getText(doc);
        }
    }

    // --- 결과 비교 (RECOVERY_SCENARIOS §1.1 공고 항목 + 후보·요약 상태) ---

    record Snapshot(List<String> notices, List<String> candidates, List<String> aiStates) {
    }

    Snapshot snapshot() {
        return new Snapshot(
                jdbc.queryForList("SELECT rtrvldsuse_seq || ':' || content_hash || ':' || match_status "
                        + "FROM recall_notice ORDER BY 1", String.class),
                jdbc.queryForList("SELECT n.rtrvldsuse_seq || ':' || c.item_id || ':' || c.method || ':' || c.status "
                        + "FROM match_candidate c JOIN recall_notice n USING (notice_id) ORDER BY 1", String.class),
                jdbc.queryForList("SELECT rtrvldsuse_seq || ':' || coalesce(ai_status, '-') || ':' || ai_retry "
                        + "|| ':' || coalesce(ai_summary::text, '-') FROM recall_notice ORDER BY 1", String.class));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private Map<String, String> matchStatuses() {
        Map<String, String> result = new java.util.HashMap<>();
        jdbc.query("SELECT rtrvldsuse_seq, match_status FROM recall_notice",
                rs -> {
                    result.put(rs.getString(1), rs.getString(2));
                });
        return result;
    }

    /** 공고의 후보를 "품목코드:방법:상태"로 */
    private List<String> candidates(String seq) {
        return jdbc.queryForList("SELECT i.item_code || ':' || c.method || ':' || c.status FROM match_candidate c "
                + "JOIN recall_notice n USING (notice_id) JOIN item i USING (item_id) WHERE n.rtrvldsuse_seq = ? "
                + "ORDER BY 1", String.class, seq);
    }

    private String lastChangedAt(String seq) {
        return jdbc.queryForObject("SELECT last_changed_at::text FROM recall_notice WHERE rtrvldsuse_seq = ?",
                String.class, seq);
    }

    private static List<I0490Row> replace(List<I0490Row> source, String seq,
                                          java.util.function.UnaryOperator<I0490Row> change) {
        return source.stream().map(r -> seq.equals(r.rtrvldsuseSeq()) ? change.apply(r) : r).toList();
    }

    private static I0490Row withReason(I0490Row r, String reason) {
        return new I0490Row(r.rtrvldsuseSeq(), r.prdtnm(), reason, r.bsshnm(), r.addr(), r.telno(), r.brcdno(),
                r.frmlcunit(), r.mnfdt(), r.rtrvlplandocRtrvlmthd(), r.distbtmlmt(), r.prdlstType(), r.imgFilePath(),
                r.prdlstCd(), r.cretDtm(), r.prdlstReportNo(), r.rtrvlGrdcdNm(), r.prdlstCdNm(), r.lcnsNo());
    }

    private static I0490Row withBarcode(I0490Row r, String barcode) {
        return new I0490Row(r.rtrvldsuseSeq(), r.prdtnm(), r.rtrvlprvns(), r.bsshnm(), r.addr(), r.telno(), barcode,
                r.frmlcunit(), r.mnfdt(), r.rtrvlplandocRtrvlmthd(), r.distbtmlmt(), r.prdlstType(), r.imgFilePath(),
                r.prdlstCd(), r.cretDtm(), r.prdlstReportNo(), r.rtrvlGrdcdNm(), r.prdlstCdNm(), r.lcnsNo());
    }

    private static I0490Row withGrade(I0490Row r, String grade) {
        return new I0490Row(r.rtrvldsuseSeq(), r.prdtnm(), r.rtrvlprvns(), r.bsshnm(), r.addr(), r.telno(),
                r.brcdno(), r.frmlcunit(), r.mnfdt(), r.rtrvlplandocRtrvlmthd(), r.distbtmlmt(), r.prdlstType(),
                r.imgFilePath(), r.prdlstCd(), r.cretDtm(), r.prdlstReportNo(), grade, r.prdlstCdNm(), r.lcnsNo());
    }

    // --- 가짜 외부 연동 ---

    /** 첫 페이지에 지정한 행을 돌려준다(5건 < 페이지 크기라 한 번에 끝). {@link #next}로 다음 1회 응답만 바꾼다 */
    static class FakeI0490Client implements I0490Client {

        private final Deque<Supplier<I0490Page>> scripted = new ArrayDeque<>();
        private List<I0490Row> rows = List.of();

        void reset(List<I0490Row> rows) {
            this.rows = rows;
            scripted.clear();
        }

        void next(Supplier<I0490Page> response) {
            scripted.add(response);
        }

        @Override
        public I0490Page fetch(int startIdx, int endIdx, LocalDate changedSince) {
            if (!scripted.isEmpty()) {
                return scripted.poll().get();
            }
            if (startIdx > 1) {
                return new I0490Page(I0490Page.NO_DATA, "없음", null, List.of());
            }
            return new I0490Page(I0490Page.OK, "정상", rows.size() - 1, rows);
        }
    }

    /** {@code enabled}가 꺼져 있으면 AI 꺼짐처럼 동작한다(다른 테스트에 영향 없게). 실패 공고는 재요청 후 실패 */
    static class FakeMatcher implements NoticeMatcher {

        final List<String> calls = new ArrayList<>();
        final List<String> summaries = new ArrayList<>();
        final Map<String, List<String>> candidates = new java.util.HashMap<>();
        final Set<String> failing = new HashSet<>();
        boolean enabled;

        void reset() {
            calls.clear();
            summaries.clear();
            candidates.clear();
            failing.clear();
            enabled = false;
        }

        @Override
        public MatchResult match(RecallNotice notice, String summary) {
            if (!enabled) {
                return MatchResult.disabled();
            }
            String seq = notice.rtrvldsuseSeq();
            calls.add(seq);
            summaries.add(summary);
            String request = "{\"PRDTNM\":\"x\"}";
            String tools = "[{\"tool\":\"searchProducts\",\"args\":{\"keyword\":\"x\"},\"resultCount\":1}]";
            if (failing.contains(seq)) {
                return MatchResult.failed("Tool 결과에 없는 itemCode: X", List.of(
                        new Attempt("RETRY", request, "{\"candidates\":[]}", tools, 5, "Tool 결과에 없는 itemCode: X"),
                        new Attempt("FAILED", request, "{\"candidates\":[]}", tools, 5, "Tool 결과에 없는 itemCode: X")),
                        "v1");
            }
            List<AiCandidate> found = candidates.getOrDefault(seq, List.of()).stream()
                    .map(code -> new AiCandidate(code, new BigDecimal("0.8"), "searchProducts 결과: " + code))
                    .toList();
            return MatchResult.success(found, found.isEmpty() ? "관련 품목 없음" : null,
                    List.of(new Attempt("SUCCESS", request, "{\"candidates\":[]}", tools, 5, null)), "v1");
        }
    }

    /** 고정 요약을 돌려준다. {@code failing}에 든 공고는 실패 결과 */
    static class FakeSummarizer implements NoticeSummarizer {

        final List<String> calls = new ArrayList<>();
        final Set<String> failing = new HashSet<>();
        boolean disabled;

        void reset() {
            calls.clear();
            failing.clear();
            disabled = false;
        }

        @Override
        public SummaryResult summarize(RecallNotice notice) {
            if (disabled) {
                return SummaryResult.disabled();
            }
            calls.add(notice.rtrvldsuseSeq());
            String request = "{\"PRDTNM\":\"" + notice.productName() + "\"}";
            if (failing.contains(notice.rtrvldsuseSeq())) {
                return SummaryResult.failed("AI 호출 실패: SocketTimeoutException", request, null, "v1", 30000);
            }
            NoticeSummary summary = new NoticeSummary("요약", HazardType.MICROBIAL, notice.productName(),
                    notice.businessName(), null, null, Severity.HIGH);
            String raw = "{\"summary\":\"요약\",\"hazardType\":\"미생물\",\"severityHint\":\"높음\"}";
            return SummaryResult.success(summary, request, raw, "v1", 10);
        }
    }
}
