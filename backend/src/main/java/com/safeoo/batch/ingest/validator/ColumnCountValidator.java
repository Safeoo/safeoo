package com.safeoo.batch.ingest.validator;

import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.safeoo.batch.ingest.RowError;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.domain.ingest.RowErrorCode;

/** 컬럼 수가 헤더(14개)와 다른 줄 → {@code INVALID_FORMAT} */
@Component
@Order(50)
public class ColumnCountValidator implements RowValidator {

    @Override
    public Optional<RowError> validate(TxnRow row, ValidationContext context) {
        if (row.malformed()) {
            return Optional.of(new RowError(RowErrorCode.INVALID_FORMAT,
                    "컬럼 수가 " + TxnRow.HEADER.size() + "개가 아님"));
        }
        return Optional.empty();
    }
}
