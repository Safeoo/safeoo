package com.safeoo.ai.tool;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.safeoo.dao.ItemDao.ItemHit;
import com.safeoo.service.item.ItemSearchService;

/** AI 후보 매칭용 품목 검색 Tool (읽기 전용, §10.4 R-14). 결과 품목 코드는 {@link ToolCallRecorder}에 남긴다. */
public class ItemSearchTool {

    private final ItemSearchService service;
    private final ToolCallRecorder recorder;

    public ItemSearchTool(ItemSearchService service, ToolCallRecorder recorder) {
        this.service = service;
        this.recorder = recorder;
    }

    @Tool(name = "searchProducts", description = "자사 완제품을 이름으로 검색한다. 이름 일부나 비슷한 이름도 찾는다. 최대 10건")
    public List<ItemHit> searchProducts(@ToolParam(description = "제품명 또는 핵심 명사") String keyword) {
        List<ItemHit> hits = service.searchProducts(keyword);
        recorder.recordSearch("searchProducts", args("keyword", keyword), hits);
        return hits;
    }

    @Tool(name = "searchMaterials", description = "자사 원재료를 이름으로 검색한다. 공급사명을 주면 그 공급사 원재료만 찾는다. "
            + "keyword를 비우고 공급사명만 주면 그 공급사의 원재료 목록을 돌려준다. 최대 10건")
    public List<ItemHit> searchMaterials(
            @ToolParam(description = "원재료명 또는 핵심 명사. 공급사 원재료 목록만 볼 때는 비운다", required = false) String keyword,
            @ToolParam(description = "공급사명(일부). 모르면 비운다", required = false) String supplierName) {
        List<ItemHit> hits = service.searchMaterials(keyword, supplierName);
        Map<String, String> args = args("keyword", keyword);
        args.put("supplierName", supplierName);
        recorder.recordSearch("searchMaterials", args, hits);
        return hits;
    }

    static Map<String, String> args(String key, String value) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(key, value);
        return m;
    }
}
