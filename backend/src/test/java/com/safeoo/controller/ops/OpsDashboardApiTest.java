package com.safeoo.controller.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import javax.sql.DataSource;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.util.FileSystemUtils;

import com.jayway.jsonpath.JsonPath;
import com.safeoo.domain.auth.Role;
import com.safeoo.service.auth.LoginUser;
import com.safeoo.service.ingest.IngestService;
import com.safeoo.support.IngestTestDb;

/**
 * 대시보드 카드 통합 테스트 (F07-01, 실제 PostgreSQL). 기대값은 명세 §9.1의 카드 정의와 샘플에서 손으로 계산했다.
 *
 * <p>지금 = 2027-05-15 10:00 KST. 정상 샘플 F01·D01을 적재한 뒤 잔량이 있는 (사업장, LOT)은 4행이다.
 * <ul>
 *   <li>F01 M0101(소비기한 2027-03-01): 기준일 이전 → 만료 1</li>
 *   <li>F01 M0412(2027-05-19), F01 P0123·D01 P0123(2027-06-12): 기준일부터 30일(06-14) 안 → 임박 3</li>
 *   <li>사업장별 재고 요약: F01, D01 → 2행</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(OpsDashboardApiTest.FixedClock.class)
class OpsDashboardApiTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final Path SAMPLES = Path.of("../docs/samples");
    private static final Path DATA_DIR = createDataDir();
    private static final List<String> ALL_CARDS =
            List.of("INVENTORY_SUMMARY", "EXPIRING", "TRANSFER_DISCREPANCY", "NEW_NOTICES", "PENDING_REVIEW");

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2027-05-15T01:00:00Z"), KST); // 10:00 KST
        }
    }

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

    @BeforeEach
    void setUp() throws IOException {
        IngestTestDb.resetWithTestMaster(jdbc, dataSource);
        jdbc.execute("TRUNCATE recall_notice RESTART IDENTITY CASCADE");
        FileSystemUtils.deleteRecursively(DATA_DIR);
        Files.createDirectories(DATA_DIR);
    }

    @Test
    @DisplayName("관리자는 카드 5개를 정해진 순서로 받고, 각 건수는 명세 정의대로 센 값이다")
    void dashboard_admin_countsEachCardBySpec() throws Exception {
        // given
        givenInventoryAndTransfers();
        givenNotices();
        // when / then
        getAs(Role.ADMIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cards[*].key", contains(ALL_CARDS.toArray())))
                .andExpect(jsonPath("$.cards[0].count").value(2))
                .andExpect(jsonPath("$.cards[0].filter.groupBy").value("site"))
                .andExpect(jsonPath("$.cards[1].count").value(3))
                .andExpect(jsonPath("$.cards[1].expiredCount").value(1))
                .andExpect(jsonPath("$.cards[1].filter.baseDate").value("2027-05-15"))
                .andExpect(jsonPath("$.cards[1].filter.days").value("30"))
                .andExpect(jsonPath("$.cards[2].count").value(2))
                .andExpect(jsonPath("$.cards[2].filter.tab").value("discrepancies"))
                .andExpect(jsonPath("$.cards[3].count").value(2))
                .andExpect(jsonPath("$.cards[3].filter.firstSeenFrom").value("2027-05-09T00:00+09:00"))
                .andExpect(jsonPath("$.cards[3].filter.firstSeenTo").value("2027-05-15T10:00+09:00"))
                .andExpect(jsonPath("$.cards[4].count").value(2))
                .andExpect(jsonPath("$.cards[4].filter.candidateStatus").value("PENDING"));
    }

    @Test
    @DisplayName("재고 카드의 건수·기준 시각은 카드의 초기 필터로 연 상세 목록의 total·dataAsOf와 같다")
    void dashboard_inventoryCards_matchLinkedListTotal() throws Exception {
        // given
        givenInventoryAndTransfers();
        String body = getAs(Role.ADMIN).andReturn().getResponse().getContentAsString();
        // when / then: 카드 → 연결 목록 (§9.1, §10.1 "카드 건수 = 목록 total")
        assertCardMatchesList(body, "INVENTORY_SUMMARY", "/api/inventory/summary");
        assertCardMatchesList(body, "EXPIRING", "/api/inventory/expiring");
        assertCardMatchesList(body, "TRANSFER_DISCREPANCY", "/api/transfers");
    }

    @Test
    @DisplayName("공고 카드의 기준 시각: 신규 공고는 공고 수집·변경 시각, 검토 대기는 후보 검토 시각까지 반영한다")
    void dashboard_noticeCards_dataAsOf() throws Exception {
        // given
        givenNotices();
        // when / then: 가장 늦은 공고 변경은 05-15 10:00:01, 후보 검토는 10:05
        getAs(Role.ADMIN)
                .andExpect(jsonPath("$.cards[3].dataAsOf").value("2027-05-15T10:00:01+09:00"))
                .andExpect(jsonPath("$.cards[4].dataAsOf").value("2027-05-15T10:05:00+09:00"));
    }

    @Test
    @DisplayName("재고관리·품질관리 담당자는 자기 역할에 허용된 카드만 받는다")
    void dashboard_byRole_onlyAllowedCards() throws Exception {
        getAs(Role.INVENTORY_MANAGER)
                .andExpect(jsonPath("$.cards[*].key", contains("INVENTORY_SUMMARY", "EXPIRING", "TRANSFER_DISCREPANCY")));
        getAs(Role.QUALITY_MANAGER)
                .andExpect(jsonPath("$.cards[*].key", contains("INVENTORY_SUMMARY", "NEW_NOTICES", "PENDING_REVIEW")));
    }

    @Test
    @DisplayName("데이터가 없으면 모든 카드가 0건이고 기준 시각은 비어 있다")
    void dashboard_empty_zeroCounts() throws Exception {
        getAs(Role.ADMIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cards", hasSize(5)))
                .andExpect(jsonPath("$.cards[*].count", everyItem(org.hamcrest.Matchers.is(0))))
                .andExpect(jsonPath("$.cards[0].dataAsOf", nullValue()))
                .andExpect(jsonPath("$.cards[3].dataAsOf", nullValue()));
    }

    @Test
    @DisplayName("최신성 경고는 사업장 수신 상태와 같고, 재고 카드에만 붙는다")
    void dashboard_freshnessWarning_onInventoryCardsOnly() throws Exception {
        // given: 테스트 마스터에는 샘플을 보내지 않는 사업장이 있어 미수신이 생긴다
        givenInventoryAndTransfers();
        String freshness = mockMvc.perform(get("/api/freshness").with(user(loginUser(Role.ADMIN))))
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> sites = JsonPath.read(freshness, "$.content");
        boolean expected = sites.stream().anyMatch(site -> !"FRESH".equals(site.get("status"))
                || (site.get("missingSeq") != null && !site.get("missingSeq").toString().isBlank()));
        // when
        String body = getAs(Role.ADMIN).andReturn().getResponse().getContentAsString();
        // then
        assertThat(expected).as("테스트 전제: 경고가 있는 상태").isTrue();
        assertThat((Boolean) JsonPath.read(body, "$.freshness.warning")).isTrue();
        assertThat(JsonPath.<List<Boolean>>read(body, "$.cards[*].feedWarning"))
                .containsExactly(true, true, true, false, false);
    }

    private void assertCardMatchesList(String dashboard, String key, String listPath) throws Exception {
        Map<String, Object> card = JsonPath.<List<Map<String, Object>>>read(dashboard, "$.cards[?(@.key == '" + key + "')]").get(0);
        @SuppressWarnings("unchecked")
        Map<String, String> filter = (Map<String, String>) card.get("filter");
        String query = filter.entrySet().stream().filter(e -> !"tab".equals(e.getKey()))
                .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("&"));
        String list = mockMvc.perform(get(listPath + "?" + query).with(user(loginUser(Role.ADMIN))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(((Number) card.get("count")).longValue()).as(key + " count = total")
                .isEqualTo(((Number) JsonPath.read(list, "$.total")).longValue());
        assertThat(card.get("dataAsOf")).as(key + " dataAsOf").isEqualTo(JsonPath.read(list, "$.dataAsOf"));
    }

    /** 샘플 F01·D01 적재 + 이동 3건(불일치 1, 입고 지연 1, 정상 입고 1). 이동 생성은 ⑩ 범위라 직접 넣는다 */
    private void givenInventoryAndTransfers() throws Exception {
        givenSample("F01", "F01_20261214090000_000001");
        givenSample("D01", "D01_20261214100000_000001");
        ingestService.runOnce();
        int f01 = jdbc.queryForObject("SELECT site_id FROM site WHERE site_code = 'F01'", Integer.class);
        int d01 = jdbc.queryForObject("SELECT site_id FROM site WHERE site_code = 'D01'", Integer.class);
        String insert = "INSERT INTO transfer (shipment_no, from_site_id, to_site_id, qty_out, qty_in, out_at, in_at, status) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        jdbc.update(insert, "SH-1", f01, d01, 100, 90, at("2027-05-13T09:00"), at("2027-05-13T15:00"), "MISMATCH");
        jdbc.update(insert, "SH-2", f01, d01, 50, null, at("2027-05-12T09:00"), null, "OVERDUE");
        jdbc.update(insert, "SH-3", f01, d01, 30, 30, at("2027-05-14T09:00"), at("2027-05-14T12:00"), "RECEIVED");
    }

    /**
     * 신규 공고 기간 = 2027-05-09 00:00 ~ 2027-05-15 10:00 (오늘 포함 7일). 안에 드는 공고는 N2, N3 → 2건.
     * 검토 대기 = PENDING 후보가 있는 공고 N1(PENDING 2개), N2(ACCEPTED+PENDING) → 2건. N3은 REJECTED뿐이다.
     */
    private void givenNotices() {
        String notice = "INSERT INTO recall_notice (rtrvldsuse_seq, prdtnm, first_seen_at, last_changed_at) VALUES (?, ?, ?, ?)";
        jdbc.update(notice, "N1", "기간 전 공고(기간 안에 수정됨)", at("2027-05-08T23:59:59"), at("2027-05-14T08:00"));
        jdbc.update(notice, "N2", "기간 시작 공고", at("2027-05-09T00:00"), at("2027-05-09T00:00"));
        jdbc.update(notice, "N3", "지금 직전 공고", at("2027-05-15T09:59"), at("2027-05-15T09:59"));
        jdbc.update(notice, "N4", "지금 이후 공고", at("2027-05-15T10:00:01"), at("2027-05-15T10:00:01"));
        List<Integer> items = jdbc.queryForList("SELECT item_id FROM item ORDER BY item_id LIMIT 2", Integer.class);
        String candidate = "INSERT INTO match_candidate (notice_id, item_id, method, status, reviewed_at) "
                + "VALUES ((SELECT notice_id FROM recall_notice WHERE rtrvldsuse_seq = ?), ?, 'MANUAL', ?, ?)";
        jdbc.update(candidate, "N1", items.get(0), "PENDING", null);
        jdbc.update(candidate, "N1", items.get(1), "PENDING", null);
        jdbc.update(candidate, "N2", items.get(0), "ACCEPTED", at("2027-05-15T10:05"));
        jdbc.update(candidate, "N2", items.get(1), "PENDING", null);
        jdbc.update(candidate, "N3", items.get(0), "REJECTED", at("2027-05-15T09:00"));
    }

    private ResultActions getAs(Role role) throws Exception {
        return mockMvc.perform(get("/api/ops/dashboard").with(user(loginUser(role))));
    }

    private static LoginUser loginUser(Role role) {
        return new LoginUser(1, role.name().toLowerCase(), "x", role.label(), role, true);
    }

    private static LocalDateTime at(String time) {
        return LocalDateTime.parse(time);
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
            return Files.createTempDirectory("safeoo-dashboard-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
