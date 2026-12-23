package com.safeoo.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.service.notice.i0490.I0490Fixtures;
import com.safeoo.service.notice.i0490.I0490NoticeMapper;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI-MATCH 전체 경로: 실제 Spring AI OpenAI 클라이언트 → 가짜 OpenAI 서버(정해 둔 응답) → Tool 실행(실제 PostgreSQL)
 * → 응답 검증. 모델이 tool_calls를 돌려주면 Spring AI가 Tool을 실행하고 그 결과를 다음 요청에 실어 보내는지,
 * 환각 itemCode면 1번 재요청 후 실패하는지 확인한다. 실제 LLM은 부르지 않는다.
 */
@SpringBootTest
class SpringAiNoticeMatcherTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Deque<String> RESPONSES = new ArrayDeque<>();
    private static final List<JsonNode> REQUESTS = new ArrayList<>();
    private static final HttpServer SERVER = startServer();

    @Autowired
    NoticeMatcher matcher;

    @Autowired
    JdbcTemplate jdbc;

    RecallNotice notice;

    @DynamicPropertySource
    static void openAi(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.openai.base-url", () -> "http://localhost:" + SERVER.getAddress().getPort() + "/v1");
        registry.add("spring.ai.openai.api-key", () -> "test-key");
    }

    @AfterAll
    static void stop() {
        SERVER.stop(0);
    }

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE item, supplier RESTART IDENTITY CASCADE");
        jdbc.update("INSERT INTO item (item_code, item_type, name, unit) VALUES "
                + "('P0001', 'PRODUCT', '양념 돼지갈비 1kg', 'EA'), ('P0002', 'PRODUCT', '훈제 오리', 'EA')");
        notice = I0490NoticeMapper.toNotice(I0490Fixtures.row("page_ok_sample", "3000238597"));
        synchronized (RESPONSES) {
            RESPONSES.clear();
            REQUESTS.clear();
        }
    }

    @Test
    @DisplayName("모델이 searchProducts를 부르면 DB를 조회해 결과를 돌려주고, Tool 결과의 품목만 후보로 받는다")
    void toolCallingRoundTrip() {
        respond(toolCall("searchProducts", "{\"keyword\":\"돼지갈비\"}"));
        respond(answer("{\"candidates\":[{\"itemCode\":\"P0001\",\"confidence\":0.85,"
                + "\"evidence\":\"searchProducts 결과: 양념 돼지갈비 1kg\"}],\"noMatchReason\":null}"));

        MatchResult r = matcher.match(notice, "요약문");

        assertThat(r.status()).isEqualTo(MatchResult.Status.SUCCESS);
        assertThat(r.candidates()).extracting(MatchResult.AiCandidate::itemCode).containsExactly("P0001");
        assertThat(r.attempts()).singleElement().satisfies(a -> {
            assertThat(a.status()).isEqualTo("SUCCESS");
            assertThat(a.toolCallsJson()).contains("searchProducts", "돼지갈비");
        });
        // 두 번째 요청에 Tool 결과(DB 조회 결과)가 tool 메시지로 실려 갔다
        assertThat(REQUESTS).hasSize(2);
        assertThat(REQUESTS.get(1).toString()).contains("\"role\":\"tool\"").contains("P0001")
                .doesNotContain("P0002");
        // 첫 요청: 시스템 프롬프트 v1, 공고 JSON, Tool 3개, strict json_schema
        String first = REQUESTS.get(0).toString();
        assertThat(first).contains("searchProducts", "searchMaterials", "getPurchaseHistory", "json_schema")
                .contains("요약문");
    }

    @Test
    @DisplayName("이름만 비슷한 완제품은 신뢰도를 0.3으로 낮추고, 공고 제조업체가 공급사인 원재료는 0.7까지 둔다")
    void match_confidenceCappedByToolFacts() {
        // given: 공고 제조업체는 태광푸드. 원재료 M0101의 공급사가 (주)태광푸드, 완제품 P0001은 이름만 비슷하다
        jdbc.update("INSERT INTO supplier (supplier_code, name, is_virtual) VALUES ('S900', '(주)태광푸드', TRUE)");
        jdbc.update("INSERT INTO item (item_code, item_type, name, unit, supplier_id) "
                + "SELECT 'M0101', 'MATERIAL', '양념 돼지갈비 소스', 'KG', supplier_id FROM supplier WHERE supplier_code = 'S900'");
        respond(toolCall("searchMaterials", "{\"keyword\":\"돼지갈비\",\"supplierName\":\"태광푸드\"}"));
        respond(toolCall("searchProducts", "{\"keyword\":\"돼지갈비\"}"));
        respond(answer("{\"candidates\":["
                + "{\"itemCode\":\"P0001\",\"confidence\":0.95,\"evidence\":\"품목명 일치\"},"
                + "{\"itemCode\":\"M0101\",\"confidence\":0.9,\"evidence\":\"공급사 (주)태광푸드\"}],"
                + "\"noMatchReason\":null}"));

        // when
        MatchResult r = matcher.match(notice, null);

        // then
        assertThat(r.status()).isEqualTo(MatchResult.Status.SUCCESS);
        assertThat(r.candidates()).extracting(MatchResult.AiCandidate::itemCode).containsExactly("M0101", "P0001");
        assertThat(r.candidates().get(0).confidence()).isEqualByComparingTo("0.7");
        assertThat(r.candidates().get(1).confidence()).isEqualByComparingTo("0.3");
        assertThat(r.candidates().get(1).evidence()).contains("서버 조정", "태광푸드");
        // 모델의 원래 응답은 로그용 Attempt에 그대로 남는다
        assertThat(r.attempts().get(0).rawResponse()).contains("0.95");
    }

    @Test
    @DisplayName("프롬프트 v3: 신뢰도 기준·근거 형식·공급사 목록 재검색 규칙이 실리고 결과에 v3가 남는다")
    void match_usesPromptV3() {
        respond(toolCall("searchProducts", "{\"keyword\":\"돼지갈비\"}"));
        respond(answer("{\"candidates\":[],\"noMatchReason\":\"자사 완제품 검색 결과가 공고 제품과 다르다\"}"));

        MatchResult r = matcher.match(notice, null);

        assertThat(r.promptVersion()).isEqualTo("v3");
        assertThat(REQUESTS.get(0).toString()).contains("confidence 기준", "일치:", "차이:", "keyword를 비우고");
    }

    @Test
    @DisplayName("이름 검색이 0건이어도 공급사명만으로 원재료 목록을 받아, 그중 품목을 후보로 낼 수 있다")
    void match_supplierOnlyMaterialList() {
        // given: 공고 제조업체 태광푸드의 원재료. 이름 표기가 공고 제품명과 달라 이름 검색에는 걸리지 않는다
        jdbc.update("INSERT INTO supplier (supplier_code, name, is_virtual) VALUES ('S900', '태광푸드', TRUE)");
        jdbc.update("INSERT INTO item (item_code, item_type, name, unit, supplier_id) "
                + "SELECT 'M0102', 'MATERIAL', '포크 립 마리네이드', 'KG', supplier_id FROM supplier WHERE supplier_code = 'S900'");
        respond(toolCall("searchMaterials", "{\"keyword\":\"양념돼지갈비\",\"supplierName\":\"태광푸드\"}"));
        respond(toolCall("searchMaterials", "{\"supplierName\":\"태광푸드\"}"));
        respond(answer("{\"candidates\":[{\"itemCode\":\"M0102\",\"confidence\":0.9,"
                + "\"evidence\":\"일치: 공급사 태광푸드. 차이: 표기 다름\"}],\"noMatchReason\":null}"));

        // when
        MatchResult r = matcher.match(notice, null);

        // then: 두 번째 Tool 결과에 M0102가 실려 갔고, 환각으로 거부되지 않는다. 매입 이력 없이 공급사만 같으면 상한 0.7
        assertThat(r.status()).isEqualTo(MatchResult.Status.SUCCESS);
        assertThat(REQUESTS.get(1).toString()).doesNotContain("M0102");
        assertThat(REQUESTS.get(2).toString()).contains("M0102", "포크 립 마리네이드");
        assertThat(r.candidates()).singleElement().satisfies(c -> {
            assertThat(c.itemCode()).isEqualTo("M0102");
            assertThat(c.confidence()).isEqualByComparingTo("0.7");
        });
    }

    @Test
    @DisplayName("RC-24: Tool 결과에 없는 itemCode면 1번 재요청하고, 또 그러면 FAILED")
    void hallucinationRetriedOnceThenFails() {
        for (int i = 0; i < 2; i++) {
            respond(toolCall("searchProducts", "{\"keyword\":\"갈비\"}"));
            respond(answer("{\"candidates\":[{\"itemCode\":\"P9999\",\"confidence\":0.9,\"evidence\":\"e\"}],"
                    + "\"noMatchReason\":null}"));
        }

        MatchResult r = matcher.match(notice, null);

        assertThat(r.status()).isEqualTo(MatchResult.Status.FAILED);
        assertThat(r.error()).contains("P9999");
        assertThat(r.attempts()).extracting(MatchResult.Attempt::status).containsExactly("RETRY", "FAILED");
        assertThat(REQUESTS.get(2).toString()).contains("직전 응답이 검증에 실패했다");
    }

    @Test
    @DisplayName("재요청에서 바로잡으면 성공")
    void retrySucceeds() {
        respond(answer("{\"candidates\":[{\"itemCode\":\"P0001\",\"confidence\":0.9,\"evidence\":\"e\"}],"
                + "\"noMatchReason\":null}"));
        respond(toolCall("searchProducts", "{\"keyword\":\"갈비\"}"));
        respond(answer("{\"candidates\":[{\"itemCode\":\"P0001\",\"confidence\":0.9,\"evidence\":\"e\"}],"
                + "\"noMatchReason\":null}"));

        MatchResult r = matcher.match(notice, null);

        assertThat(r.status()).isEqualTo(MatchResult.Status.SUCCESS);
        assertThat(r.attempts()).extracting(MatchResult.Attempt::status).containsExactly("RETRY", "SUCCESS");
    }

    @Test
    @DisplayName("검색 Tool 없이 후보 없음으로 답하면 재요청하고, 재요청에서 검색한 뒤의 후보 없음은 받는다")
    void noMatchWithoutSearchRetried() {
        respond(answer("{\"candidates\":[],\"noMatchReason\":\"관련 품목 없음\"}"));
        respond(toolCall("searchProducts", "{\"keyword\":\"요거트\"}"));
        respond(answer("{\"candidates\":[],\"noMatchReason\":\"검색 결과에 요거트가 없다\"}"));

        MatchResult r = matcher.match(notice, null);

        assertThat(r.status()).isEqualTo(MatchResult.Status.SUCCESS);
        assertThat(r.candidates()).isEmpty();
        assertThat(r.noMatchReason()).isEqualTo("검색 결과에 요거트가 없다");
        assertThat(r.attempts()).extracting(MatchResult.Attempt::status).containsExactly("RETRY", "SUCCESS");
        assertThat(r.attempts().get(0).error()).contains("searchProducts");
        assertThat(REQUESTS.get(1).toString()).contains("직전 응답이 검증에 실패했다");
    }

    @Test
    @DisplayName("재요청에서도 검색 없이 후보 없음이면 FAILED (NO_MATCH로 확정하지 않는다)")
    void noMatchWithoutSearchTwiceFails() {
        respond(answer("{\"candidates\":[],\"noMatchReason\":\"관련 품목 없음\"}"));
        respond(answer("{\"candidates\":[],\"noMatchReason\":\"관련 품목 없음\"}"));

        MatchResult r = matcher.match(notice, null);

        assertThat(r.status()).isEqualTo(MatchResult.Status.FAILED);
        assertThat(r.attempts()).extracting(MatchResult.Attempt::status).containsExactly("RETRY", "FAILED");
    }

    @Test
    @DisplayName("호출 실패(HTTP 500)는 재요청하지 않고 예외 종류만 남긴다")
    void httpErrorFails() {
        respond("!500");

        MatchResult r = matcher.match(notice, null);

        assertThat(r.status()).isEqualTo(MatchResult.Status.FAILED);
        assertThat(r.error()).startsWith("AI 호출 실패: ").doesNotContain("test-key");
        assertThat(r.attempts()).hasSize(1);
    }

    // --- 가짜 OpenAI 서버 ---

    private static void respond(String body) {
        synchronized (RESPONSES) {
            RESPONSES.add(body);
        }
    }

    private static String toolCall(String name, String argumentsJson) {
        return completion("{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[{\"id\":\"call_1\",\"type\":\"function\","
                + "\"function\":{\"name\":\"" + name + "\",\"arguments\":" + JSON.writeValueAsString(argumentsJson) + "}}]}",
                "tool_calls");
    }

    private static String answer(String content) {
        return completion("{\"role\":\"assistant\",\"content\":" + JSON.writeValueAsString(content) + "}", "stop");
    }

    private static String completion(String message, String finishReason) {
        return "{\"id\":\"chatcmpl-1\",\"object\":\"chat.completion\",\"created\":1,\"model\":\"gpt-4.1-mini\","
                + "\"choices\":[{\"index\":0,\"message\":" + message + ",\"finish_reason\":\"" + finishReason + "\"}],"
                + "\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1,\"total_tokens\":2}}";
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String response;
                synchronized (RESPONSES) {
                    REQUESTS.add(JSON.readTree(body));
                    response = RESPONSES.poll();
                }
                int status = 200;
                if (response == null || response.startsWith("!")) {
                    status = response == null ? 500 : Integer.parseInt(response.substring(1));
                    response = "{\"error\":{\"message\":\"stub\",\"type\":\"server_error\"}}";
                }
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
