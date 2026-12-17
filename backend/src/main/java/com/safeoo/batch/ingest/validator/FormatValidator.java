package com.safeoo.batch.ingest.validator;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.safeoo.batch.ingest.RowError;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.domain.ingest.RowErrorCode;

/**
 * 기본 컬럼 형식 → {@code INVALID_FORMAT} (§8.2 컬럼·식별자 형식).
 * 컬럼 길이와 수량 자릿수도 여기서 막는다. DB 컬럼보다 긴 값이 Writer까지 가면 chunk 전체가 실패해 적재가 멈춘다.
 */
@Component
@Order(200)
public class FormatValidator implements RowValidator {

    private static final Pattern TXN_ID = Pattern.compile("^(F0[1-5]|D(0[1-9]|1\\d|20))-T\\d{9}$");
    private static final Pattern OCCURRED_AT = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\+09:00$");
    private static final Pattern DECIMAL = Pattern.compile("^[+-]?\\d+(\\.\\d+)?$");
    private static final Set<String> ITEM_TYPES = Set.of("PRODUCT", "MATERIAL");
    private static final Set<String> UNITS = Set.of("EA", "KG");
    /** qty DECIMAL(15,3): 소수 셋째 자리까지, 정수부 12자리까지 */
    private static final int QTY_SCALE = 3;
    private static final int QTY_INTEGER_DIGITS = 12;

    @Override
    public Optional<RowError> validate(TxnRow row, ValidationContext context) {
        if (!TXN_ID.matcher(row.txnId()).matches()) {
            return invalid("txn_id 형식이 아님: " + row.txnId());
        }
        if (!OCCURRED_AT.matcher(row.occurredAt()).matches() || !parsesAsTime(row.occurredAt())) {
            return invalid("occurred_at은 yyyy-MM-ddTHH:mm:ss+09:00: " + row.occurredAt());
        }
        if (!ITEM_TYPES.contains(row.itemType())) {
            return invalid("item_type은 PRODUCT/MATERIAL: " + row.itemType());
        }
        if (!UNITS.contains(row.normalizedUnit())) {
            return invalid("unit은 EA/KG: " + row.unit());
        }
        Optional<RowError> qty = validateQty(row.qty());
        if (qty.isPresent()) {
            return qty;
        }
        return validateLengths(row);
    }

    private static Optional<RowError> validateQty(String value) {
        if (!DECIMAL.matcher(value).matches()) {
            return invalid("qty가 숫자가 아님: " + value);
        }
        BigDecimal qty = new BigDecimal(value);
        if (qty.scale() > QTY_SCALE || qty.precision() - qty.scale() > QTY_INTEGER_DIGITS) {
            return invalid("qty는 정수부 12자리, 소수 3자리까지: " + value);
        }
        return Optional.empty();
    }

    /** {@code inventory_txn}·{@code lot} 컬럼 길이 (§8.2 컬럼 표, §8.3 DDL) */
    private static Optional<RowError> validateLengths(TxnRow row) {
        if (row.itemCode().length() > 20) {
            return invalid("item_code가 20자를 넘음");
        }
        if (row.lotNo().length() > 40) {
            return invalid("lot_no가 40자를 넘음");
        }
        if (row.counterpartyType().length() > 10 || row.counterpartyCode().length() > 10) {
            return invalid("counterparty_type·counterparty_code가 10자를 넘음");
        }
        if (row.refNo().length() > 40) {
            return invalid("ref_no가 40자를 넘음");
        }
        return Optional.empty();
    }

    private static boolean parsesAsTime(String value) {
        try {
            OffsetDateTime.parse(value);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private static Optional<RowError> invalid(String message) {
        return Optional.of(new RowError(RowErrorCode.INVALID_FORMAT, message));
    }
}
