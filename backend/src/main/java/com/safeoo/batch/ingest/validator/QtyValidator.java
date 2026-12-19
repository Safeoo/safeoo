package com.safeoo.batch.ingest.validator;

import java.math.BigDecimal;
import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.safeoo.batch.ingest.RowError;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.domain.ingest.RowErrorCode;

/**
 * 수량이 0 이하이거나 {@code EA}인데 소수 → {@code INVALID_QTY} (§7.1 단위, §8.2).
 * 증감 방향은 거래 유형이 정하므로, 음수 수량을 받으면 출고가 재고를 늘리게 된다.
 */
@Component
@Order(700)
public class QtyValidator implements RowValidator {

    @Override
    public Optional<RowError> validate(TxnRow row, ValidationContext context) {
        BigDecimal qty = new BigDecimal(row.qty());
        if (qty.signum() <= 0) {
            return Optional.of(new RowError(RowErrorCode.INVALID_QTY, "qty는 0보다 커야 함: " + row.qty()));
        }
        if (row.normalizedUnit().equals("EA") && qty.stripTrailingZeros().scale() > 0) {
            return Optional.of(new RowError(RowErrorCode.INVALID_QTY, "EA 수량은 정수만: " + row.qty()));
        }
        return Optional.empty();
    }
}
