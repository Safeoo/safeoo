package com.safeoo.batch.ingest;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;

import com.safeoo.dao.IngestTxnDao.TxnInsert;
import com.safeoo.domain.ingest.TxnType;

/**
 * 검증을 통과해 Writer로 가는 거래. 코드는 ID로 바뀌어 있고 수량은 부호가 붙은 증감이다.
 *
 * @param occurredAt KST 시각(DB {@code TIMESTAMP}는 KST로 저장, §7.1 기준 시각)
 * @param contentHash 같은 거래 ID의 재전송이 같은 내용인지 비교하는 값 (⑩ TXN_CONFLICT 판정)
 */
public record ValidTxn(
        int lineNo, String rawLine, String sourceTxnId, TxnType type, int siteId, int itemId, String lotNo,
        BigDecimal qtyDelta, String counterpartyType, String counterpartyCode, String refNo,
        LocalDateTime occurredAt, LocalDate mfgDate, LocalDate expiryDate, String contentHash) {

    public TxnInsert toInsert(long lotId, long fileId) {
        return new TxnInsert(siteId, sourceTxnId, type.name(), lotId, qtyDelta, counterpartyType, counterpartyCode,
                refNo, occurredAt, fileId, contentHash);
    }

    /**
     * 검증기를 모두 통과한 행만 넣는다. 날짜 형식이 틀리면 {@link java.time.format.DateTimeParseException}.
     */
    static ValidTxn of(TxnRow row, int siteId, int itemId) {
        TxnType type = TxnType.valueOf(row.txnType());
        BigDecimal qty = new BigDecimal(row.qty());
        return new ValidTxn(row.lineNo(), row.rawLine(), row.txnId(), type, siteId, itemId, row.lotNo(),
                type.toDelta(qty), emptyToNull(row.counterpartyType()), emptyToNull(row.counterpartyCode()),
                emptyToNull(row.refNo()), OffsetDateTime.parse(row.occurredAt()).toLocalDateTime(),
                parseDate(row.mfgDate()), parseDate(row.expiryDate()), contentHash(row));
    }

    /**
     * 표준화한 14개 값(앞뒤 공백 제거, 단위 대문자, 수량은 끝 0 제거)을 구분자로 이어 SHA-256.
     * {@code 1000.000}과 {@code 1000}, {@code kg}와 {@code KG}는 같은 내용으로 본다.
     */
    static String contentHash(TxnRow row) {
        String qty = new BigDecimal(row.qty()).stripTrailingZeros().toPlainString();
        String joined = String.join("\u001f", List.of(row.txnId(), row.txnType(), row.occurredAt(), row.siteCode(),
                row.itemType(), row.itemCode(), row.lotNo(), qty, row.normalizedUnit(), row.counterpartyType(),
                row.counterpartyCode(), row.refNo(), row.mfgDate(), row.expiryDate()));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(joined.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static LocalDate parseDate(String value) {
        return value.isEmpty() ? null : LocalDate.parse(value);
    }

    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }
}
