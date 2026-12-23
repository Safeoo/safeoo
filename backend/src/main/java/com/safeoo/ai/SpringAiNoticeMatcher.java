package com.safeoo.ai;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.openai.OpenAiChatModel.ResponseFormat;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.safeoo.ai.MatchResult.AiCandidate;
import com.safeoo.ai.MatchResult.Attempt;
import com.safeoo.ai.tool.ItemSearchTool;
import com.safeoo.ai.tool.PurchaseHistoryTool;
import com.safeoo.ai.tool.ToolCallRecorder;
import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.service.item.ItemSearchService;

import tools.jackson.databind.json.JsonMapper;

/**
 * AI-MATCH (PROJECT_SPEC §10.4, F06-02). 읽기 전용 Tool로 자사 품목을 찾게 하고, 응답은 strict json_schema로 받는다.
 *
 * <p>응답 검증에 실패하면(환각 itemCode 등) 오류를 알려 주고 1번 다시 요청한다. 그래도 실패하면 {@code FAILED}.
 * 호출 자체의 실패(타임아웃·HTTP 오류)는 다시 요청하지 않는다. 다음 실행에서 다시 시도한다(§10.7).
 * 검증을 통과한 후보는 {@link ConfidenceCap}으로 신뢰도 상한을 적용한다(공고 제조업체를 Tool 결과로 확인한 정도).
 * Tool은 호출마다 새로 만든다. 그 호출에서 Tool이 돌려준 품목 코드만 후보로 인정하기 위해서다.
 */
@Component
@ConditionalOnProperty(name = "safeoo.ai.enabled", havingValue = "true", matchIfMissing = true)
class SpringAiNoticeMatcher implements NoticeMatcher {

    static final String PROMPT_ID = "ai-match";
    /**
     * {@code ai_call_log.prompt_version}(10자)에 들어가는 버전. 파일 이름은 {@code ai-match_v3}.
     * v2: 신뢰도 기준표·근거 형식. v3: 이름 검색이 0건이면 공급사명만으로 원재료 목록을 보고 물품으로 판단
     */
    static final String PROMPT_VERSION = "v3";
    static final int MAX_ATTEMPTS = 2;

    private final ChatClient chatClient;
    private final JsonMapper jsonMapper;
    private final AiMatchMapper mapper;
    private final ItemSearchService itemSearch;
    private final String systemPrompt;
    private final ResponseFormat responseFormat;

    SpringAiNoticeMatcher(ChatModel chatModel, JsonMapper jsonMapper, ItemSearchService itemSearch) {
        this.chatClient = ChatClient.create(chatModel);
        this.jsonMapper = jsonMapper;
        this.mapper = new AiMatchMapper(jsonMapper);
        this.itemSearch = itemSearch;
        this.systemPrompt = read("prompts/" + PROMPT_ID + "_" + PROMPT_VERSION + ".st");
        this.responseFormat = ResponseFormat.builder()
                .type(ResponseFormat.Type.JSON_SCHEMA)
                .jsonSchema(read("prompts/" + PROMPT_ID + "_" + PROMPT_VERSION + ".schema.json"))
                .strict(true)
                .build();
    }

    @Override
    public MatchResult match(RecallNotice notice, String summary) {
        List<Attempt> attempts = new ArrayList<>();
        String request = userMessage(notice, summary);
        String feedback = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            ToolCallRecorder recorder = new ToolCallRecorder();
            long started = System.nanoTime();
            String raw = null;
            try {
                ChatResponse response = chatClient.prompt()
                        .messages(messages(request, feedback))
                        .tools(new ItemSearchTool(itemSearch, recorder), new PurchaseHistoryTool(itemSearch, recorder))
                        .options(OpenAiChatOptions.builder().responseFormat(responseFormat))
                        .call()
                        .chatResponse();
                raw = response == null || response.getResult() == null ? null : response.getResult().getOutput().getText();
                if (raw == null || raw.isBlank()) {
                    throw new AiResponseException("AI 응답이 비어 있습니다");
                }
                AiMatchMapper.Parsed parsed = mapper.toResult(raw, recorder.itemCodes(), recorder.searched());
                List<AiCandidate> candidates = ConfidenceCap.apply(parsed.candidates(), notice.businessName(),
                        recorder.suppliers(), recorder.purchaseSuppliers());
                attempts.add(new Attempt("SUCCESS", request, raw, toolCalls(recorder), elapsedMs(started), null));
                return MatchResult.success(candidates, parsed.noMatchReason(), attempts, PROMPT_VERSION);
            } catch (AiResponseException e) {
                boolean last = attempt == MAX_ATTEMPTS;
                attempts.add(new Attempt(last ? "FAILED" : "RETRY", request, raw, toolCalls(recorder),
                        elapsedMs(started), e.getMessage()));
                if (last) {
                    return MatchResult.failed(e.getMessage(), attempts, PROMPT_VERSION);
                }
                feedback = e.getMessage();
            } catch (RuntimeException e) {
                // 타임아웃·연결 실패·HTTP 오류. 메시지에 키가 들어가지 않게 예외 종류만 남긴다(F06-06)
                String error = "AI 호출 실패: " + e.getClass().getSimpleName();
                attempts.add(new Attempt("FAILED", request, raw, toolCalls(recorder), elapsedMs(started), error));
                return MatchResult.failed(error, attempts, PROMPT_VERSION);
            }
        }
        throw new IllegalStateException("도달하지 않는다");
    }

    private List<Message> messages(String request, String feedback) {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(systemPrompt));
        messages.add(new UserMessage(request));
        if (feedback != null) {
            messages.add(new UserMessage("직전 응답이 검증에 실패했다: " + feedback
                    + ". Tool을 다시 호출해 Tool 결과에 있는 itemCode만 써서 다시 답하라."));
        }
        return messages;
    }

    /** 입력: 공고 요약 + 원문 핵심 필드(§10.4). 원문 필드명 JSON, 빈 값은 "" */
    String userMessage(RecallNotice n, String summary) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("summary", orEmpty(summary));
        fields.put("PRDTNM", orEmpty(n.productName()));
        fields.put("BSSHNM", orEmpty(n.businessName()));
        fields.put("PRDLST_TYPE", orEmpty(n.productType()));
        fields.put("RTRVLPRVNS", orEmpty(n.reason()));
        return jsonMapper.writeValueAsString(fields);
    }

    private String toolCalls(ToolCallRecorder recorder) {
        return jsonMapper.writeValueAsString(recorder.calls());
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    private static long elapsedMs(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }

    private static String read(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("프롬프트 파일을 읽을 수 없습니다: " + path, e);
        }
    }
}
