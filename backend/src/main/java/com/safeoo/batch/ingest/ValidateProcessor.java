package com.safeoo.batch.ingest;

import java.time.format.DateTimeParseException;
import java.util.List;

import org.springframework.batch.infrastructure.item.ItemProcessor;

import com.safeoo.batch.ingest.RowValidator.ValidationContext;
import com.safeoo.domain.ingest.RowErrorCode;

/**
 * 검증기를 순서대로 실행하고, 통과한 행을 {@link ValidTxn}으로 바꾼다(F02-02).
 * 실패한 행은 {@link RowValidationException}을 던져 Skip되고 나머지 행은 계속 처리한다.
 */
public class ValidateProcessor implements ItemProcessor<TxnRow, ValidTxn> {

    private final List<RowValidator> validators;
    private final ValidationContext context;

    public ValidateProcessor(List<RowValidator> validators, ValidationContext context) {
        this.validators = List.copyOf(validators);
        this.context = context;
    }

    @Override
    public ValidTxn process(TxnRow row) {
        for (RowValidator validator : validators) {
            validator.validate(row, context).ifPresent(error -> {
                throw new RowValidationException(error);
            });
        }
        int siteId = context.master().site(row.siteCode()).orElseThrow().siteId();
        int itemId = context.master().item(row.itemCode()).orElseThrow().itemId();
        try {
            return ValidTxn.of(row, siteId, itemId);
        } catch (DateTimeParseException e) {
            // 날짜 형식은 조건부 컬럼 검증(⑩)이 맡는다. 그 전까지 잘못된 날짜가 적재를 멈추지 않게 여기서 격리한다
            throw new RowValidationException(new RowError(RowErrorCode.INVALID_FORMAT,
                    "mfg_date·expiry_date는 yyyy-MM-dd: " + e.getParsedString()));
        }
    }
}
