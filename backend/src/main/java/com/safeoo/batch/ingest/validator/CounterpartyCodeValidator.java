package com.safeoo.batch.ingest.validator;

import java.util.Optional;
import java.util.Set;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.safeoo.batch.ingest.RowError;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.domain.ingest.RowErrorCode;

/**
 * 거래 상대 코드가 그 유형의 마스터에 없음 → {@code UNKNOWN_CODE}.
 * 거래 상대 유형이 거래 유형과 맞는지(SUPPLIER/SITE/CUSTOMER)는 조건부 컬럼 검증(⑩, 600번대)이 먼저 본다.
 */
@Component
@Order(650)
public class CounterpartyCodeValidator implements RowValidator {

    private static final Set<String> TYPES = Set.of("SITE", "CUSTOMER", "SUPPLIER");

    @Override
    public Optional<RowError> validate(TxnRow row, ValidationContext context) {
        String type = row.counterpartyType();
        String code = row.counterpartyCode();
        if (code.isEmpty() || !TYPES.contains(type) || context.master().knowsCounterparty(type, code)) {
            return Optional.empty();
        }
        return Optional.of(new RowError(RowErrorCode.UNKNOWN_CODE, "미등록 거래 상대: " + type + " " + code));
    }
}
