package com.safeoo.ai.tool;

import java.util.List;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.safeoo.dao.ItemDao.PurchaseRecord;
import com.safeoo.service.item.ItemSearchService;

/** 원재료 매입 이력 Tool (읽기 전용). 공급사·입고일을 근거로 인용하게 한다. */
public class PurchaseHistoryTool {

    private final ItemSearchService service;
    private final ToolCallRecorder recorder;

    public PurchaseHistoryTool(ItemSearchService service, ToolCallRecorder recorder) {
        this.service = service;
        this.recorder = recorder;
    }

    @Tool(name = "getPurchaseHistory", description = "자사 원재료의 입고(매입) 이력을 최근 순으로 최대 20건 조회한다")
    public List<PurchaseRecord> getPurchaseHistory(@ToolParam(description = "원재료 품목 코드") String itemCode) {
        List<PurchaseRecord> records = service.purchaseHistory(itemCode);
        recorder.recordCall("getPurchaseHistory", ItemSearchTool.args("itemCode", itemCode), records.size());
        return records;
    }
}
