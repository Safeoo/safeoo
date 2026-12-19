package com.safeoo.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** 설정에 따라 어떤 구현이 뜨는지. JsonMapper는 Boot 자동 설정 것을 쓴다. LLM은 호출하지 않는다. */
class NoticeSummarizerWiringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, OpenAiChatAutoConfiguration.class, ToolCallingAutoConfiguration.class))
            .withUserConfiguration(SpringAiNoticeSummarizer.class, DisabledNoticeSummarizer.class);

    @Test
    @DisplayName("safeoo.ai.enabled=false면 AI 꺼짐 구현이 뜬다")
    void disabled() {
        runner.withPropertyValues("safeoo.ai.enabled=false", "spring.ai.openai.api-key=")
                .run(ctx -> assertThat(ctx.getBean(NoticeSummarizer.class)).isInstanceOf(DisabledNoticeSummarizer.class));
    }

    @Test
    @DisplayName("기본값은 AI 구현이다")
    void enabledByDefault() {
        runner.withPropertyValues("spring.ai.openai.api-key=dummy")
                .run(ctx -> assertThat(ctx.getBean(NoticeSummarizer.class)).isInstanceOf(SpringAiNoticeSummarizer.class));
    }

    @Test
    @DisplayName("LLM 키가 비어 있어도 앱은 뜬다(application.yml 기본값 \"\"). 키가 아예 없으면 OpenAI 자동 설정이 실패한다")
    void startsWithEmptyKey() {
        runner.withPropertyValues("spring.ai.openai.api-key=")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }
}
