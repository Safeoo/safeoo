package com.safeoo.batch.ingest.validator;

import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.safeoo.batch.ingest.RowError;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.domain.ingest.RowErrorCode;

/**
 * {@code site_code} 또는 거래 ID의 사업장이 파일 사업장과 다름 → {@code SITE_MISMATCH} (§8.2).
 * 거래 ID 사업장까지 보는 이유: 멱등키 (site, txn_id)가 엉뚱한 사업장의 거래와 겹치지 않게.
 */
@Component
@Order(400)
public class SiteValidator implements RowValidator {

    @Override
    public Optional<RowError> validate(TxnRow row, ValidationContext context) {
        String fileSite = context.fileSiteCode();
        if (!row.siteCode().equals(fileSite)) {
            return Optional.of(new RowError(RowErrorCode.SITE_MISMATCH,
                    "site_code " + row.siteCode() + " ≠ 파일 사업장 " + fileSite));
        }
        if (!row.txnId().startsWith(fileSite + "-")) {
            return Optional.of(new RowError(RowErrorCode.SITE_MISMATCH,
                    "txn_id " + row.txnId() + "의 사업장 ≠ 파일 사업장 " + fileSite));
        }
        return Optional.empty();
    }
}
