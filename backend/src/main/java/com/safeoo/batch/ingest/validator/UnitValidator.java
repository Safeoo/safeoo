package com.safeoo.batch.ingest.validator;

import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.safeoo.batch.ingest.RowError;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.domain.ingest.RowErrorCode;

/** 단위가 품목 마스터와 다름 → {@code UNIT_MISMATCH} (§7.1 단위). 대소문자는 구분하지 않는다. */
@Component
@Order(710)
public class UnitValidator implements RowValidator {

    @Override
    public Optional<RowError> validate(TxnRow row, ValidationContext context) {
        String masterUnit = context.master().item(row.itemCode()).orElseThrow().unit();
        if (!row.normalizedUnit().equals(masterUnit)) {
            return Optional.of(new RowError(RowErrorCode.UNIT_MISMATCH,
                    row.itemCode() + "의 단위는 " + masterUnit + ": " + row.unit()));
        }
        return Optional.empty();
    }
}
