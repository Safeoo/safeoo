package com.safeoo.batch.ingest.validator;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.safeoo.batch.ingest.RowError;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.domain.ingest.RowErrorCode;

/** 모든 유형에 필수인 9개 컬럼(§8.2 필수 Y)이 비어 있음 → {@code MISSING_FIELD}. 유형별 조건부 필수는 ⑩. */
@Component
@Order(100)
public class RequiredFieldValidator implements RowValidator {

    @Override
    public Optional<RowError> validate(TxnRow row, ValidationContext context) {
        Map<String, String> required = new LinkedHashMap<>();
        required.put("txn_id", row.txnId());
        required.put("txn_type", row.txnType());
        required.put("occurred_at", row.occurredAt());
        required.put("site_code", row.siteCode());
        required.put("item_type", row.itemType());
        required.put("item_code", row.itemCode());
        required.put("lot_no", row.lotNo());
        required.put("qty", row.qty());
        required.put("unit", row.unit());
        return required.entrySet().stream()
                .filter(e -> e.getValue().isEmpty())
                .findFirst()
                .map(e -> new RowError(RowErrorCode.MISSING_FIELD, e.getKey() + " 없음"));
    }
}
