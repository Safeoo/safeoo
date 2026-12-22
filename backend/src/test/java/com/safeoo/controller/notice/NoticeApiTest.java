package com.safeoo.controller.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;
import com.safeoo.dao.MatchCandidateDao;
import com.safeoo.domain.InvalidStateTransitionException;
import com.safeoo.domain.auth.Role;
import com.safeoo.domain.notice.CandidateStatus.Decision;
import com.safeoo.service.auth.LoginUser;
import com.safeoo.service.notice.CandidateReviewService;

/**
 * 공고 목록·상세(F05-02), 후보 검토(F06-04), 수동 검색·추가(F06-05) API 통합 테스트(실제 PostgreSQL).
 * 기대값은 명세 §9.1(카드 기준), §10.1(정렬·오류·dataAsOf), §10.2(파라미터), §7.4(후보 상태)에서 손으로 계산했다.
 *
 * <p>지금 = 2027-05-15 10:00 KST. 공고 4건(최초 수집 순: C 05-15 09:59:10, B 05-13, A 05-10, D 05-08).
 * <ul>
 *   <li>A: 규칙 매칭, 요약 성공. 후보 3(대기: AI 0.6·바코드 규칙, 기각: AI 0.9)</li>
 *   <li>B: AI 후보, 요약 실패. 후보 1(대기: AI 0.8)</li>
 *   <li>C: 후보 없음(AI가 이유를 남김), 요약 성공</li>
 *   <li>D: 최근 7일 밖에서 처음 수집, 05-14에 내용 변경. 후보 1(05-12 채택 → 공고 변경 전 검토)</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(NoticeApiTest.FixedClock.class)
class NoticeApiTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2027-05-15T01:00:00Z"), KST); // 10:00 KST
        }
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CandidateReviewService reviewService;

    @Autowired
    MatchCandidateDao candidateDao;

    @Autowired
    TransactionTemplate tx;

    int reviewerId;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE recall_notice, match_candidate, ai_call_log, item RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE batch_step_execution_context, batch_step_execution, batch_job_execution_context, "
                + "batch_job_execution_params, batch_job_execution, batch_job_instance CASCADE");
        jdbc.update("DELETE FROM app_user WHERE username = 'notice-api-qa'");
        reviewerId = jdbc.queryForObject("INSERT INTO app_user (username, password_hash, role, name) "
                + "VALUES ('notice-api-qa', 'x', 'QUALITY_MANAGER', '품질 담당') RETURNING user_id", Integer.class);
        jdbc.update("INSERT INTO item (item_code, item_type, name, unit, is_recall_linked) VALUES "
                + "('P-001', 'PRODUCT', '양념 돼지갈비 1kg', 'EA', TRUE), "
                + "('P-002', 'PRODUCT', '훈제 오리', 'EA', FALSE), "
                + "('M-001', 'MATERIAL', '국산 볶음참깨', 'KG', FALSE)");
        givenNotices();
    }

    // --- F05-02 목록 ---

    @Test
    @DisplayName("목록은 최초 수집 시각 ↓ 순서이고, 공고별 후보 수·대기 후보 수와 요약 위해 유형을 준다")
    void notices_default_sortedByFirstSeenDesc() throws Exception {
        getAs(Role.QUALITY_MANAGER, get("/api/notices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(50))
                .andExpect(jsonPath("$.content[*].rtrvldsuseSeq", contains("C", "B", "A", "D")))
                .andExpect(jsonPath("$.content[2].candidateCount").value(3))
                .andExpect(jsonPath("$.content[2].pendingCount").value(2))
                .andExpect(jsonPath("$.content[2].hazardType").value("미생물"))
                .andExpect(jsonPath("$.content[1].hazardType", nullValue()))
                .andExpect(jsonPath("$.content[0].firstSeenAt").value("2027-05-15T09:59:10+09:00"));
    }

    @Test
    @DisplayName("매칭 상태·등록일 기간·최초 수집 기간·후보 상태로 거르고, 등록일 종료일은 그날 전체를 포함한다")
    void notices_filters() throws Exception {
        assertSeqs(get("/api/notices").param("matchStatus", "RULE_MATCHED"), "A", "D");
        // 등록일 05-12 ~ 05-14: B(05-12 23:59:59), C(05-14 00:00)
        assertSeqs(get("/api/notices").param("from", "2027-05-12").param("to", "2027-05-14"), "C", "B");
        // 최초 수집 시각은 양 끝 포함: 05-10 19:30 ~ 05-13 19:30 → B, A
        assertSeqs(get("/api/notices").param("firstSeenFrom", "2027-05-10T19:30+09:00")
                .param("firstSeenTo", "2027-05-13T19:30+09:00"), "B", "A");
        // 다른 오프셋으로 줘도 같은 시각이다(UTC 10:30 = KST 19:30)
        assertSeqs(get("/api/notices").param("firstSeenFrom", "2027-05-10T10:30Z")
                .param("firstSeenTo", "2027-05-13T10:30Z"), "B", "A");
        // 후보 상태는 공고 단위: A는 대기 2개여도 1건
        assertSeqs(get("/api/notices").param("candidateStatus", "PENDING"), "B", "A");
        assertSeqs(get("/api/notices").param("candidateStatus", "ACCEPTED"), "D");
    }

    @Test
    @DisplayName("페이지를 나눠도 total은 전체 건수다")
    void notices_paging() throws Exception {
        getAs(Role.ADMIN, get("/api/notices").param("page", "1").param("size", "1"))
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.content[*].rtrvldsuseSeq", contains("B")));
    }

    @Test
    @DisplayName("기준 시각: 후보 상태로 거르면 후보 검토 시각까지, 아니면 공고 수집·변경 시각까지 반영한다")
    void notices_dataAsOf() throws Exception {
        getAs(Role.QUALITY_MANAGER, get("/api/notices"))
                .andExpect(jsonPath("$.dataAsOf").value("2027-05-15T09:59:10+09:00"));
        getAs(Role.QUALITY_MANAGER, get("/api/notices").param("candidateStatus", "PENDING"))
                .andExpect(jsonPath("$.dataAsOf").value("2027-05-15T09:59:30+09:00"));
    }

    @Test
    @DisplayName("대시보드 신규 공고·검토 대기 카드의 건수·기준 시각은 카드의 초기 필터로 연 목록의 total·dataAsOf와 같다")
    void notices_matchDashboardCards() throws Exception {
        String dashboard = getAs(Role.QUALITY_MANAGER, get("/api/ops/dashboard"))
                .andReturn().getResponse().getContentAsString();

        for (String key : List.of("NEW_NOTICES", "PENDING_REVIEW")) {
            Map<String, Object> card = JsonPath.<List<Map<String, Object>>>read(dashboard,
                    "$.cards[?(@.key == '" + key + "')]").get(0);
            @SuppressWarnings("unchecked")
            Map<String, String> filter = (Map<String, String>) card.get("filter");
            MockHttpServletRequestBuilder list = get("/api/notices");
            filter.forEach(list::param);
            String body = getAs(Role.QUALITY_MANAGER, list).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertThat(((Number) card.get("count")).longValue()).as(key + " count = total")
                    .isEqualTo(((Number) JsonPath.read(body, "$.total")).longValue());
            assertThat(card.get("dataAsOf")).as(key + " dataAsOf").isEqualTo(JsonPath.read(body, "$.dataAsOf"));
        }
        // 손으로 센 값: 신규 공고 = A·B·C(D는 05-08 수집), 검토 대기 = A·B
        assertThat(JsonPath.<List<Integer>>read(dashboard, "$.cards[?(@.key == 'NEW_NOTICES')].count")).containsExactly(3);
        assertThat(JsonPath.<List<Integer>>read(dashboard, "$.cards[?(@.key == 'PENDING_REVIEW')].count")).containsExactly(2);
    }

    @Test
    @DisplayName("잘못된 조건은 400 VALIDATION_FAILED와 필드를 알려 준다")
    void notices_invalidParameters() throws Exception {
        assertInvalid(get("/api/notices").param("matchStatus", "UNKNOWN"), "matchStatus");
        assertInvalid(get("/api/notices").param("candidateStatus", "DONE"), "candidateStatus");
        assertInvalid(get("/api/notices").param("from", "2027-05-14").param("to", "2027-05-12"), "to");
        assertInvalid(get("/api/notices").param("firstSeenFrom", "2027-05-10T19:30"), "firstSeenFrom");
        assertInvalid(get("/api/notices").param("size", "201"), "size");
    }

    // --- F05-02 상세 ---

    @Test
    @DisplayName("상세: 요약에 성공한 공고는 저장된 요약 구조 그대로, 후보 없음이면 AI가 쓴 이유를 준다")
    void notice_detail_summary() throws Exception {
        getAs(Role.ADMIN, get("/api/notices/" + noticeId("A")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productName").value("돼지갈비 양념"))
                .andExpect(jsonPath("$.reason").value("대장균 기준 초과"))
                .andExpect(jsonPath("$.aiStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.aiSummary.summary").value("요약A"))
                .andExpect(jsonPath("$.aiSummary.severityHint").value("높음"))
                .andExpect(jsonPath("$.aiSummary.keyIdentifiers.expiry").value("2027-06-01"))
                .andExpect(jsonPath("$.aiSummary.keyIdentifiers.mfgDate", nullValue()));
        getAs(Role.ADMIN, get("/api/notices/" + noticeId("C")))
                .andExpect(jsonPath("$.matchStatus").value("NO_MATCH"))
                .andExpect(jsonPath("$.aiNoMatchReason").value("자사 품목에 해당 제품이 없다"))
                .andExpect(jsonPath("$.lastAiError", nullValue()));
    }

    @Test
    @DisplayName("상세: 요약에 실패한 공고도 200이고, 요약 없이 원문과 마지막 실패 사유를 준다(§10.1)")
    void notice_detail_aiFailed() throws Exception {
        getAs(Role.QUALITY_MANAGER, get("/api/notices/" + noticeId("B")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiStatus").value("AI_FAILED"))
                .andExpect(jsonPath("$.aiRetry").value(1))
                .andExpect(jsonPath("$.aiSummary", nullValue()))
                .andExpect(jsonPath("$.reason").value("이물(금속) 혼입"))
                .andExpect(jsonPath("$.lastAiError").value("AI 호출 실패: SocketTimeoutException"));
    }

    @Test
    @DisplayName("없는 공고는 404 NOT_FOUND")
    void notice_notFound() throws Exception {
        getAs(Role.QUALITY_MANAGER, get("/api/notices/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        getAs(Role.QUALITY_MANAGER, get("/api/notices/999999/candidates"))
                .andExpect(status().isNotFound());
    }

    // --- F06-02 후보 조회 ---

    @Test
    @DisplayName("후보는 대기 우선, 신뢰도 ↓(값 없음은 뒤), 후보 ID ↑. AI 후보가 있으면 aiGenerated")
    void candidates_sorted() throws Exception {
        getAs(Role.ADMIN, get("/api/notices/" + noticeId("A") + "/candidates"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchStatus").value("RULE_MATCHED"))
                .andExpect(jsonPath("$.aiGenerated").value(true))
                .andExpect(jsonPath("$.candidates[*].item.itemCode", contains("P-002", "P-001", "M-001")))
                .andExpect(jsonPath("$.candidates[*].status", contains("PENDING", "PENDING", "REJECTED")))
                .andExpect(jsonPath("$.candidates[1].method").value("RULE_BARCODE"))
                .andExpect(jsonPath("$.candidates[1].confidence", nullValue()))
                .andExpect(jsonPath("$.candidates[1].item.virtual").value(true))
                .andExpect(jsonPath("$.candidates[2].reviewedBy").value("품질 담당"))
                .andExpect(jsonPath("$.candidates[2].reviewedBeforeChange").value(false));
    }

    @Test
    @DisplayName("공고 내용이 바뀌기 전에 검토한 후보는 reviewedBeforeChange로 구분한다")
    void candidates_reviewedBeforeChange() throws Exception {
        getAs(Role.QUALITY_MANAGER, get("/api/notices/" + noticeId("D") + "/candidates"))
                .andExpect(jsonPath("$.aiGenerated").value(false))
                .andExpect(jsonPath("$.candidates[0].status").value("ACCEPTED"))
                .andExpect(jsonPath("$.candidates[0].reviewedBeforeChange").value(true));
    }

    // --- F06-04 후보 검토 ---

    @Test
    @DisplayName("품질관리 담당자가 채택하면 바뀐 후보를 돌려주고 검토자·시각·코멘트를 남긴다. 다시 검토하면 409")
    void review_acceptThenAgain_conflict() throws Exception {
        long candidate = candidateId("A", "P-002");

        String body = postAs(Role.QUALITY_MANAGER, "/api/candidates/" + candidate + "/review",
                "{\"decision\":\"ACCEPT\",\"comment\":\" 제품명·업체 일치 \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidateId").value(candidate))
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.reviewedBy").value("품질 담당"))
                .andExpect(jsonPath("$.reviewComment").value("제품명·업체 일치"))
                .andReturn().getResponse().getContentAsString();
        assertThat(OffsetDateTime.parse(JsonPath.read(body, "$.reviewedAt")))
                .isEqualTo(OffsetDateTime.parse("2027-05-15T10:00:00+09:00"));
        assertThat(jdbc.queryForObject("SELECT reviewed_by FROM match_candidate WHERE candidate_id = ?",
                Integer.class, candidate)).isEqualTo(reviewerId);

        postAs(Role.QUALITY_MANAGER, "/api/candidates/" + candidate + "/review", "{\"decision\":\"REJECT\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        assertThat(candidateStatus(candidate)).isEqualTo("ACCEPTED");
    }

    @Test
    @DisplayName("기각도 같은 규칙이다. 코멘트는 비워도 된다")
    void review_reject() throws Exception {
        long candidate = candidateId("B", "P-001");

        postAs(Role.QUALITY_MANAGER, "/api/candidates/" + candidate + "/review", "{\"decision\":\"REJECT\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reviewComment", nullValue()));
    }

    @Test
    @DisplayName("관리자·재고관리 담당자는 검토할 수 없다(403). 후보 상태는 그대로다")
    void review_otherRoles_forbidden() throws Exception {
        long candidate = candidateId("A", "P-002");

        postAs(Role.ADMIN, "/api/candidates/" + candidate + "/review", "{\"decision\":\"ACCEPT\"}")
                .andExpect(status().isForbidden());
        postAs(Role.INVENTORY_MANAGER, "/api/candidates/" + candidate + "/review", "{\"decision\":\"ACCEPT\"}")
                .andExpect(status().isForbidden());
        assertThat(candidateStatus(candidate)).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("결정 값이 틀리거나 코멘트가 500자를 넘으면 400, 없는 후보는 404")
    void review_invalid() throws Exception {
        long candidate = candidateId("A", "P-002");
        String url = "/api/candidates/" + candidate + "/review";

        postAs(Role.QUALITY_MANAGER, url, "{\"decision\":\"APPROVE\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("decision"));
        postAs(Role.QUALITY_MANAGER, url, "{\"decision\":\"ACCEPT\",\"comment\":\"" + "가".repeat(501) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("comment"));
        postAs(Role.QUALITY_MANAGER, url, "not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        postAs(Role.QUALITY_MANAGER, "/api/candidates/999999/review", "{\"decision\":\"ACCEPT\"}")
                .andExpect(status().isNotFound());
        assertThat(candidateStatus(candidate)).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("다른 사람이 검토 중인 후보를 동시에 검토하면 먼저 끝난 검토만 반영되고 뒤 요청은 이미 검토됨(409)이다")
    void review_concurrent_onlyFirstApplies() throws Exception {
        long candidate = candidateId("A", "P-002");
        CountDownLatch locked = new CountDownLatch(1);

        // 첫 번째 검토: 행을 잠근 채 잠시 머문 뒤 채택하고 커밋한다
        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> tx.executeWithoutResult(s -> {
            candidateDao.findStatusForUpdate(candidate);
            locked.countDown();
            sleep(300);
            candidateDao.updateReview(candidate, "ACCEPTED", reviewerId, LocalDateTime.of(2027, 5, 15, 10, 0), null);
        }));
        assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();

        // 두 번째 검토는 잠금이 풀릴 때까지 기다렸다가 바뀐 상태(ACCEPTED)를 본다
        assertThatThrownBy(() -> reviewService.review(candidate, Decision.REJECT, null, loginUser(Role.QUALITY_MANAGER)))
                .isInstanceOf(InvalidStateTransitionException.class);
        first.get(5, TimeUnit.SECONDS);
        assertThat(candidateStatus(candidate)).isEqualTo("ACCEPTED");
    }

    // --- F06-05 수동 검색·추가 ---

    @Test
    @DisplayName("수동 검색은 완제품·원재료를 이름으로 찾고, 유형을 주면 그 유형만 찾는다")
    void searchItems() throws Exception {
        getAs(Role.ADMIN, get("/api/items/search").param("q", "돼지갈비"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].itemCode", contains("P-001")));
        getAs(Role.QUALITY_MANAGER, get("/api/items/search").param("q", "참깨").param("type", "MATERIAL"))
                .andExpect(jsonPath("$.content[*].itemCode", contains("M-001")));
        getAs(Role.QUALITY_MANAGER, get("/api/items/search").param("q", "참깨").param("type", "PRODUCT"))
                .andExpect(jsonPath("$.content.length()").value(0));
        assertInvalid(get("/api/items/search").param("q", " "), "q");
        assertInvalid(get("/api/items/search").param("q", "참깨").param("type", "LOT"), "type");
    }

    @Test
    @DisplayName("F06-05: 수동 추가한 품목은 MANUAL·PENDING 후보(201)이고, 채택까지 이어진다. 같은 품목을 다시 넣으면 409")
    void addManual_thenAccept() throws Exception {
        long notice = noticeId("C");

        String body = postAs(Role.QUALITY_MANAGER, "/api/notices/" + notice + "/candidates", "{\"itemCode\":\"M-001\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.noticeId").value(notice))
                .andExpect(jsonPath("$.item.itemCode").value("M-001"))
                .andExpect(jsonPath("$.item.type").value("MATERIAL"))
                .andExpect(jsonPath("$.method").value("MANUAL"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.evidence", containsString("품질 담당")))
                .andReturn().getResponse().getContentAsString();
        int candidate = JsonPath.read(body, "$.candidateId");

        postAs(Role.QUALITY_MANAGER, "/api/notices/" + notice + "/candidates", "{\"itemCode\":\"M-001\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        postAs(Role.QUALITY_MANAGER, "/api/candidates/" + candidate + "/review", "{\"decision\":\"ACCEPT\"}")
                .andExpect(status().isOk());
        getAs(Role.QUALITY_MANAGER, get("/api/notices/" + notice + "/candidates"))
                .andExpect(jsonPath("$.candidates[*].status", contains("ACCEPTED")));
        assertSeqs(get("/api/notices").param("candidateStatus", "ACCEPTED"), "C", "D");
    }

    @Test
    @DisplayName("수동 추가: 등록되지 않은 품목·빈 코드는 400, 없는 공고는 404, 관리자는 403")
    void addManual_invalid() throws Exception {
        long notice = noticeId("C");

        postAs(Role.QUALITY_MANAGER, "/api/notices/" + notice + "/candidates", "{\"itemCode\":\"NOPE\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("itemCode"));
        postAs(Role.QUALITY_MANAGER, "/api/notices/" + notice + "/candidates", "{\"itemCode\":\" \"}")
                .andExpect(status().isBadRequest());
        postAs(Role.QUALITY_MANAGER, "/api/notices/999999/candidates", "{\"itemCode\":\"M-001\"}")
                .andExpect(status().isNotFound());
        postAs(Role.ADMIN, "/api/notices/" + notice + "/candidates", "{\"itemCode\":\"M-001\"}")
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM match_candidate WHERE notice_id = ?", Integer.class, notice))
                .isZero();
    }

    // --- 준비 ---

    private void givenNotices() {
        String notice = "INSERT INTO recall_notice (rtrvldsuse_seq, prdtnm, rtrvlprvns, bsshnm, rtrvl_grdcd_nm, cret_dtm, "
                + "first_seen_at, last_changed_at, match_status, ai_status, ai_retry, ai_summary) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))";
        jdbc.update(notice, "A", "돼지갈비 양념", "대장균 기준 초과", "업체A", "1등급", at("2027-05-10T09:00"),
                at("2027-05-10T19:30"), at("2027-05-10T19:30"), "RULE_MATCHED", "SUCCESS", 0,
                "{\"summary\":\"요약A\",\"hazardType\":\"미생물\",\"severityHint\":\"높음\",\"keyIdentifiers\":"
                        + "{\"productName\":\"돼지갈비\",\"manufacturer\":\"업체A\",\"mfgDate\":null,\"expiry\":\"2027-06-01\"}}");
        jdbc.update(notice, "B", "냉동 만두", "이물(금속) 혼입", "업체B", "2등급", at("2027-05-12T23:59:59"),
                at("2027-05-13T19:30"), at("2027-05-13T19:30"), "AI_CANDIDATES", "AI_FAILED", 1, null);
        jdbc.update(notice, "C", "요거트", "세균수 초과", "업체C", "3등급", at("2027-05-14T00:00"),
                at("2027-05-15T09:59:10"), at("2027-05-15T09:59:10"), "NO_MATCH", "SUCCESS", 0,
                "{\"summary\":\"요약C\",\"hazardType\":\"미생물\",\"severityHint\":\"낮음\",\"keyIdentifiers\":"
                        + "{\"productName\":\"요거트\",\"manufacturer\":\"업체C\",\"mfgDate\":null,\"expiry\":null}}");
        jdbc.update(notice, "D", "참깨", "표시기준 위반", "업체D", null, at("2027-04-01T00:00"),
                at("2027-05-08T23:59:59"), at("2027-05-14T08:00"), "RULE_MATCHED", null, 0, null);

        candidate("A", "P-001", "RULE_BARCODE", null, "PENDING", null);
        candidate("A", "P-002", "AI", "0.600", "PENDING", null);
        candidate("A", "M-001", "AI", "0.900", "REJECTED", at("2027-05-15T09:59:30"));
        candidate("B", "P-001", "AI", "0.800", "PENDING", null);
        candidate("D", "P-002", "RULE_REPORT_NO", null, "ACCEPTED", at("2027-05-12T10:00"));

        String log = "INSERT INTO ai_call_log (purpose, prompt_id, prompt_version, ref_type, ref_id, response_json, "
                + "status, error, created_at) VALUES (?, ?, 'v1', 'NOTICE', ?, CAST(? AS jsonb), ?, ?, ?)";
        jdbc.update(log, "AI_SUM", "ai-sum", noticeId("B"), null, "FAILED", "AI 호출 실패: SocketTimeoutException",
                at("2027-05-13T19:31"));
        jdbc.update(log, "AI_MATCH", "ai-match", noticeId("C"), null, "FAILED", "이전 내용의 실패",
                at("2027-05-15T09:00"));
        jdbc.update(log, "AI_MATCH", "ai-match", noticeId("C"),
                "{\"candidates\":[],\"noMatchReason\":\"자사 품목에 해당 제품이 없다\"}", "SUCCESS", null,
                at("2027-05-15T09:59:20"));
    }

    private void candidate(String seq, String itemCode, String method, String confidence, String status,
                           LocalDateTime reviewedAt) {
        jdbc.update("INSERT INTO match_candidate (notice_id, item_id, method, confidence, evidence, status, "
                        + "reviewed_by, reviewed_at) VALUES (?, (SELECT item_id FROM item WHERE item_code = ?), ?, "
                        + "CAST(? AS numeric), ?, ?, ?, ?)",
                noticeId(seq), itemCode, method, confidence, method + " 근거", status,
                reviewedAt == null ? null : reviewerId, reviewedAt);
    }

    private long noticeId(String seq) {
        return jdbc.queryForObject("SELECT notice_id FROM recall_notice WHERE rtrvldsuse_seq = ?", Long.class, seq);
    }

    private long candidateId(String seq, String itemCode) {
        return jdbc.queryForObject("SELECT c.candidate_id FROM match_candidate c JOIN item i USING (item_id) "
                + "WHERE c.notice_id = ? AND i.item_code = ?", Long.class, noticeId(seq), itemCode);
    }

    private String candidateStatus(long candidateId) {
        return jdbc.queryForObject("SELECT status FROM match_candidate WHERE candidate_id = ?", String.class,
                candidateId);
    }

    private void assertSeqs(MockHttpServletRequestBuilder request, String... seqs) throws Exception {
        getAs(Role.QUALITY_MANAGER, request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(seqs.length))
                .andExpect(jsonPath("$.content[*].rtrvldsuseSeq", contains((Object[]) seqs)));
    }

    private void assertInvalid(MockHttpServletRequestBuilder request, String field) throws Exception {
        getAs(Role.QUALITY_MANAGER, request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value(field));
    }

    private ResultActions getAs(Role role, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(user(loginUser(role))));
    }

    private ResultActions postAs(Role role, String url, String json) throws Exception {
        return mockMvc.perform(post(url).with(user(loginUser(role))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private LoginUser loginUser(Role role) {
        return new LoginUser(reviewerId, "notice-api-qa", "x", "품질 담당", role, true);
    }

    private static LocalDateTime at(String text) {
        return LocalDateTime.parse(text);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
