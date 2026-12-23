package com.safeoo.ai.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.annotation.Tool;

/**
 * F06-04 인수 조건 "AI는 상태를 ACCEPTED로 바꿀 수 없음": LLM에 주는 Tool은 읽기 전용 3개뿐이다(§7.4, §10.4).
 * 후보 검토는 품질관리 담당자 API(POST /api/candidates/{id}/review)로만 한다. 상태를 바꾸는 Tool이 생기면 이 테스트가 실패한다.
 */
class AiToolsReadOnlyTest {

    @Test
    @DisplayName("AI Tool은 품목 검색·원재료 검색·매입 이력 조회뿐이다")
    void tools_areReadOnlySearchesOnly() {
        List<String> tools = Stream.of(ItemSearchTool.class, PurchaseHistoryTool.class)
                .flatMap(c -> Arrays.stream(c.getDeclaredMethods()))
                .map(m -> m.getAnnotation(Tool.class))
                .filter(t -> t != null)
                .map(Tool::name)
                .toList();

        assertThat(tools).containsExactlyInAnyOrder("searchProducts", "searchMaterials", "getPurchaseHistory");
    }

    @Test
    @DisplayName("Tool 클래스는 후보·공고 DAO를 갖지 않는다(검색 서비스에만 기댄다)")
    void tools_dependOnSearchServiceOnly() {
        for (Class<?> tool : List.of(ItemSearchTool.class, PurchaseHistoryTool.class)) {
            assertThat(Arrays.stream(tool.getDeclaredFields()).map(f -> f.getType().getSimpleName()))
                    .as(tool.getSimpleName())
                    .containsExactlyInAnyOrder("ItemSearchService", "ToolCallRecorder");
        }
        assertThat(Arrays.stream(ItemSearchTool.class.getDeclaredMethods()).map(Method::getName))
                .noneMatch(name -> name.startsWith("update") || name.startsWith("accept") || name.startsWith("review"));
    }
}
