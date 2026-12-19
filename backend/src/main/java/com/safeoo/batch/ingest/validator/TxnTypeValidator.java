package com.safeoo.batch.ingest.validator;

import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.safeoo.batch.ingest.RowError;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.domain.ingest.RowErrorCode;
import com.safeoo.domain.ingest.TxnType;

/** 8종 외 거래 유형 → {@code UNSUPPORTED_TYPE} (§7.1) */
@Component
@Order(300)
public class TxnTypeValidator implements RowValidator {

    @Override
    public Optional<RowError> validate(TxnRow row, ValidationContext context) {
        if (TxnType.find(row.txnType()).isEmpty()) {
            return Optional.of(new RowError(RowErrorCode.UNSUPPORTED_TYPE, "지원하지 않는 거래 유형: " + row.txnType()));
        }
        return Optional.empty();
    }
}
