package com.safeoo.ai.tool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.safeoo.dao.ItemDao.ItemHit;
import com.safeoo.dao.ItemDao.PurchaseRecord;

/**
 * LLM 호출 1번 동안 Tool이 돌려준 품목 코드와 호출 내역을 모은다.
 * 응답의 itemCode가 여기에 없으면 환각으로 보고 거부한다(F06-02 인수 조건). 호출마다 새로 만든다.
 * 신뢰도 상한(ConfidenceCap)을 위해 품목의 공급사와 매입처 이름도 Tool 결과 그대로 남긴다. 모델이 쓴 근거 문장은 믿지 않는다.
 */
public class ToolCallRecorder {

    public record ToolCall(String tool, Map<String, String> args, int resultCount) {
    }

    private static final Set<String> SEARCH_TOOLS = Set.of("searchProducts", "searchMaterials");

    private final Set<String> itemCodes = new LinkedHashSet<>();
    private final List<ToolCall> calls = new ArrayList<>();
    /** 품목 코드 → 품목 공급사 이름(완제품은 null) */
    private final Map<String, String> suppliers = new HashMap<>();
    /** 품목 코드 → 매입 이력에 나온 공급사 이름 */
    private final Map<String, Set<String>> purchaseSuppliers = new HashMap<>();

    synchronized void recordSearch(String tool, Map<String, String> args, List<ItemHit> hits) {
        calls.add(new ToolCall(tool, args, hits.size()));
        for (ItemHit hit : hits) {
            itemCodes.add(hit.itemCode());
            suppliers.put(hit.itemCode(), hit.supplierName());
        }
    }

    synchronized void recordPurchases(String itemCode, Map<String, String> args, List<PurchaseRecord> records) {
        calls.add(new ToolCall("getPurchaseHistory", args, records.size()));
        if (itemCode == null) {
            return;
        }
        Set<String> names = purchaseSuppliers.computeIfAbsent(itemCode.trim(), k -> new LinkedHashSet<>());
        for (PurchaseRecord r : records) {
            if (r.supplierName() != null) {
                names.add(r.supplierName());
            }
        }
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

    /** 품목 코드 → 공급사 이름. 공급사가 없는 품목(완제품)은 값이 null이라 {@link LinkedHashMap}으로 돌려준다 */
    public synchronized Map<String, String> suppliers() {
        return new LinkedHashMap<>(suppliers);
    }

    /** 품목 코드 → 매입 이력의 공급사 이름. {@code getPurchaseHistory}를 부른 품목만 있다 */
    public synchronized Map<String, Set<String>> purchaseSuppliers() {
        Map<String, Set<String>> copy = new LinkedHashMap<>();
        purchaseSuppliers.forEach((code, names) -> copy.put(code, Set.copyOf(names)));
        return copy;
    }
}
