package com.safeoo.ai.tool;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * LLM 호출 1번 동안 Tool이 돌려준 품목 코드와 호출 내역을 모은다.
 * 응답의 itemCode가 여기에 없으면 환각으로 보고 거부한다(F06-02 인수 조건). 호출마다 새로 만든다.
 */
public class ToolCallRecorder {

    public record ToolCall(String tool, Map<String, String> args, int resultCount) {
    }

    private static final Set<String> SEARCH_TOOLS = Set.of("searchProducts", "searchMaterials");

    private final Set<String> itemCodes = new LinkedHashSet<>();
    private final List<ToolCall> calls = new ArrayList<>();

    synchronized void record(String tool, Map<String, String> args, List<String> returnedItemCodes) {
        calls.add(new ToolCall(tool, args, returnedItemCodes.size()));
        itemCodes.addAll(returnedItemCodes);
    }

    synchronized void recordCall(String tool, Map<String, String> args, int resultCount) {
        calls.add(new ToolCall(tool, args, resultCount));
    }

    public synchronized Set<String> itemCodes() {
        return Set.copyOf(itemCodes);
    }

    public synchronized List<ToolCall> calls() {
        return List.copyOf(calls);
    }

    /** 품목 검색 Tool({@code searchProducts}, {@code searchMaterials})을 한 번이라도 불렀는가 */
    public synchronized boolean searched() {
        return calls.stream().anyMatch(c -> SEARCH_TOOLS.contains(c.tool()));
    }
}
