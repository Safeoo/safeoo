package com.safeoo.ai;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.openai.OpenAiChatModel.ResponseFormat;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import com.safeoo.domain.notice.NoticeSummary;
import com.safeoo.domain.notice.RecallNotice;

import tools.jackson.databind.json.JsonMapper;

/**
 * AI-SUM (PROJECT_SPEC §10.4). 프롬프트 {@code prompts/ai-sum_v1.st}, 응답은 strict json_schema로 받는다.
 * 재시도는 여기서 하지 않는다. 실패는 {@code AI_FAILED}로 남기고 다음 실행에서 다시 시도한다(§10.7).
 */
@Component
@ConditionalOnProperty(name = "safeoo.ai.enabled", havingValue = "true", matchIfMissing = true)
class SpringAiNoticeSummarizer implements NoticeSummarizer {

    static final String PROMPT_ID = "ai-sum";
    /** {@code ai_call_log.prompt_version}(10자)에 들어가는 버전. 파일 이름은 {@code ai-sum_v1} */
    static final String PROMPT_VERSION = "v1";

    private final ChatClient chatClient;
    private final JsonMapper jsonMapper;
    private final AiSummaryMapper mapper;
    private final String systemPrompt;
    private final ResponseFormat responseFormat;

    SpringAiNoticeSummarizer(ChatModel chatModel, JsonMapper jsonMapper) {
        this.chatClient = ChatClient.create(chatModel);
        this.jsonMapper = jsonMapper;
        this.mapper = new AiSummaryMapper(jsonMapper);
        this.systemPrompt = read("prompts/" + PROMPT_ID + "_" + PROMPT_VERSION + ".st");
        this.responseFormat = ResponseFormat.builder()
                .type(ResponseFormat.Type.JSON_SCHEMA)
                .jsonSchema(read("prompts/" + PROMPT_ID + "_" + PROMPT_VERSION + ".schema.json"))
                .strict(true)
                .build();
    }

    @Override
    public SummaryResult summarize(RecallNotice notice) {
        long started = System.nanoTime();
        String raw = null;
        String request = null;
        try {
            request = userMessage(notice);
            ChatResponse response = chatClient.prompt()
                    .messages(new SystemMessage(systemPrompt), new UserMessage(request))
                    .options(OpenAiChatOptions.builder().responseFormat(responseFormat))
                    .call()
                    .chatResponse();
            raw = response == null || response.getResult() == null ? null : response.getResult().getOutput().getText();
            if (raw == null || raw.isBlank()) {
                return SummaryResult.failed("AI 응답이 비어 있습니다", request, raw, PROMPT_VERSION, elapsedMs(started));
            }
            NoticeSummary summary = mapper.toSummary(raw);
            return SummaryResult.success(summary, request, raw, PROMPT_VERSION, elapsedMs(started));
        } catch (AiResponseException e) {
            return SummaryResult.failed(e.getMessage(), request, raw, PROMPT_VERSION, elapsedMs(started));
        } catch (RuntimeException e) {
            // 타임아웃·연결 실패·HTTP 오류. 메시지에 키가 들어가지 않게 예외 종류만 남긴다(F06-06)
            return SummaryResult.failed("AI 호출 실패: " + e.getClass().getSimpleName(), request, raw, PROMPT_VERSION, elapsedMs(started));
        }
    }

    /** 입력은 §10.4의 공고 필드 7개. ③ 평가(v1, 40건)와 같은 형식: 원문 필드명 JSON, 빈 값은 "" */
    String userMessage(RecallNotice n) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("PRDTNM", orEmpty(n.productName()));
        fields.put("RTRVLPRVNS", orEmpty(n.reason()));
        fields.put("BSSHNM", orEmpty(n.businessName()));
        fields.put("PRDLST_TYPE", orEmpty(n.productType()));
        fields.put("MNFDT", orEmpty(n.mfgDateText()));
        fields.put("DISTBTMLMT", orEmpty(n.expiryDateText()));
        fields.put("RTRVL_GRDCD_NM", orEmpty(n.gradeName()));
        return jsonMapper.writeValueAsString(fields);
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
