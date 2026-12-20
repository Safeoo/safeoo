package com.safeoo.batch.ingest.validator;

import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.safeoo.batch.ingest.RowError;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.domain.ingest.RowErrorCode;

/** 품목 마스터에 없는 품목 코드 → {@code UNKNOWN_CODE} */
@Component
@Order(500)
public class ItemCodeValidator implements RowValidator {

    @Override
    public Optional<RowError> validate(TxnRow row, ValidationContext context) {
        if (context.master().item(row.itemCode()).isEmpty()) {
            return Optional.of(new RowError(RowErrorCode.UNKNOWN_CODE, "미등록 품목: " + row.itemCode()));
        }
        return Optional.empty();
    }
}
