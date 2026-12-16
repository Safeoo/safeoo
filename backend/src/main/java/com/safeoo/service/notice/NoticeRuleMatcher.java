package com.safeoo.service.notice;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.safeoo.domain.notice.MatchMethod;
import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.domain.notice.RuleMatch;

/**
 * 규칙 매칭 (F05-03, PROJECT_SPEC §7.4): ① 바코드 정확 일치 → ② 품목제조보고번호 정확 일치.
 * 바코드로 하나라도 찾으면 품목제조보고번호는 보지 않는다. 결과가 비면 AI 매칭(F06-02) 대상이다.
 */
@Component
public class NoticeRuleMatcher {

    public List<RuleMatch> match(RecallNotice notice, ItemFinder finder) {
        List<RuleMatch> byBarcode = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        for (String barcode : notice.barcodes()) {
            for (Long itemId : finder.findItemIdsByBarcode(barcode)) {
                if (seen.add(itemId)) {
                    byBarcode.add(new RuleMatch(itemId, MatchMethod.RULE_BARCODE, barcode));
                }
            }
        }
        if (!byBarcode.isEmpty() || notice.reportNo() == null) {
            return List.copyOf(byBarcode);
        }
        return finder.findItemIdsByReportNo(notice.reportNo()).stream()
                .distinct()
                .map(itemId -> new RuleMatch(itemId, MatchMethod.RULE_REPORT_NO, notice.reportNo()))
                .toList();
    }
}
