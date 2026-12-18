package com.safeoo.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel.ResponseFormat;
import org.springframework.ai.openai.OpenAiChatOptions;

import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.service.notice.i0490.I0490Fixtures;
import com.safeoo.service.notice.i0490.I0490NoticeMapper;

import tools.jackson.databind.json.JsonMapper;

/** LLM 대신 고정 응답을 돌려주는 ChatModel로 요청 형식과 실패 처리를 확인한다(CONVENTIONS §3.2). */
class SpringAiNoticeSummarizerTest {

    private Prompt lastPrompt;

    private SpringAiNoticeSummarizer summarizer(Function<Prompt, String> reply) {
        ChatModel model = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                lastPrompt = prompt;
                return new ChatResponse(List.of(new Generation(new AssistantMessage(reply.apply(prompt)))));
            }

            /** 실제 OpenAiChatModel처럼 기본 옵션이 OpenAI 옵션이어야 요청 옵션이 합쳐진다 */
            @Override
            public ChatOptions getOptions() {
                return OpenAiChatOptions.builder().build();
            }
        };
        return new SpringAiNoticeSummarizer(model, JsonMapper.builder().build());
    }

    private static RecallNotice notice(String seq) {
        return I0490NoticeMapper.toNotice(I0490Fixtures.row("page_ok_sample", seq));
    }

    @Test
    @DisplayName("성공: 요약과 응답 원문, 프롬프트 버전을 돌려준다")
    void success() {
        SummaryResult r = summarizer(p -> AiSummaryMapperTest.VALID).summarize(notice("3000238597"));

        assertThat(r.status()).isEqualTo(SummaryResult.Status.SUCCESS);
        assertThat(r.summary().productName()).isEqualTo("양념돼지갈비");
        assertThat(r.rawResponse()).isEqualTo(AiSummaryMapperTest.VALID);
        assertThat(r.promptVersion()).isEqualTo("ai-sum_v1");
    }

    @Test
    @DisplayName("요청: 시스템 프롬프트 v1, 공고 필드 7개 JSON(빈 값은 \"\"), strict json_schema")
    void request() {
        summarizer(p -> AiSummaryMapperTest.VALID).summarize(notice("3000238597"));

        assertThat(lastPrompt.getInstructions()).extracting(m -> m.getMessageType())
                .containsExactly(MessageType.SYSTEM, MessageType.USER);
        assertThat(lastPrompt.getInstructions().get(0).getText()).startsWith("너는 식품 회수 공고를 품질관리 담당자에게 요약하는 도우미다.");
        assertThat(lastPrompt.getInstructions().get(1).getText()).isEqualTo(
                "{\"PRDTNM\":\"양념돼지갈비\",\"RTRVLPRVNS\":\"알레르기 유발 물질(돼지고기, 쇠고기, 대두, 밀, 우유, 토마토) 표시 미표기\","
                        + "\"BSSHNM\":\"태광푸드\",\"PRDLST_TYPE\":\"즉석판매제조가공업 제조식품\","
                        + "\"MNFDT\":\"(제조일자) 2025.12.12. ~ 2026.12.09.\",\"DISTBTMLMT\":\"(소비기한) 제조일로부터 1년\","
                        + "\"RTRVL_GRDCD_NM\":\"1등급\"}");
        ResponseFormat format = ((OpenAiChatOptions) lastPrompt.getOptions()).getResponseFormat();
        assertThat(format.getType()).isEqualTo(ResponseFormat.Type.JSON_SCHEMA);
        assertThat(format.getStrict()).isTrue();
        assertThat(format.getJsonSchema()).contains("영업·신고 위반");
    }

    @Test
    @DisplayName("계약과 다른 응답은 실패로 돌려주고 원문은 남긴다(ai_call_log)")
    void invalidResponse() {
        SummaryResult r = summarizer(p -> "{\"summary\": \"요약\"}").summarize(notice("3000238597"));

        assertThat(r.status()).isEqualTo(SummaryResult.Status.FAILED);
        assertThat(r.rawResponse()).isEqualTo("{\"summary\": \"요약\"}");
        assertThat(r.summary()).isNull();
    }

    @Test
    @DisplayName("호출 예외(타임아웃 등)는 실패로 돌려주고, 예외 메시지는 남기지 않는다")
    void callFails() {
        SummaryResult r = summarizer(p -> {
            throw new IllegalStateException("Authorization: Bearer secret-key");
        }).summarize(notice("3000238597"));

        assertThat(r.status()).isEqualTo(SummaryResult.Status.FAILED);
        assertThat(r.error()).isEqualTo("AI 호출 실패: IllegalStateException").doesNotContain("secret-key");
    }

    @Test
    @DisplayName("AI 꺼짐 구현은 LLM을 부르지 않는다")
    void disabled() {
        assertThat(new DisabledNoticeSummarizer().summarize(notice("3000238597")).status())
                .isEqualTo(SummaryResult.Status.DISABLED);
    }
}
