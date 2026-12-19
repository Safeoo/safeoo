package com.safeoo.batch.ingest;

import static com.safeoo.batch.ingest.TxnRowFixtures.aTxnRow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.safeoo.batch.ingest.RowValidator.ValidationContext;
import com.safeoo.batch.ingest.validator.ColumnCountValidator;
import com.safeoo.batch.ingest.validator.CounterpartyCodeValidator;
import com.safeoo.batch.ingest.validator.FormatValidator;
import com.safeoo.batch.ingest.validator.ItemCodeValidator;
import com.safeoo.batch.ingest.validator.QtyValidator;
import com.safeoo.batch.ingest.validator.RequiredFieldValidator;
import com.safeoo.batch.ingest.validator.SiteValidator;
import com.safeoo.batch.ingest.validator.TxnTypeValidator;
import com.safeoo.batch.ingest.validator.UnitValidator;
import com.safeoo.domain.ingest.RowErrorCode;
import com.safeoo.domain.ingest.TxnType;

class ValidateProcessorTest {

    /** Spring이 @Order로 정렬해 주입하는 것과 같은 순서 */
    private final ValidateProcessor processor = new ValidateProcessor(List.of(
            new ColumnCountValidator(), new RequiredFieldValidator(), new FormatValidator(), new TxnTypeValidator(),
            new SiteValidator(), new ItemCodeValidator(), new CounterpartyCodeValidator(),
            new QtyValidator(), new UnitValidator()),
            new ValidationContext("F01", TxnRowFixtures.master()));

    @Nested
    class 통과 {

        @Test
        @DisplayName("원재료 입고는 ID로 바뀌고 수량이 증가 방향이다")
        void process_receipt_convertsCodesToIds() {
            // when
            ValidTxn txn = processor.process(aTxnRow().build());
            // then
            assertThat(txn.type()).isEqualTo(TxnType.MATERIAL_RECEIPT);
            assertThat(txn.siteId()).isEqualTo(1);
            assertThat(txn.itemId()).isEqualTo(412);
            assertThat(txn.qtyDelta()).isEqualByComparingTo("1000");
            assertThat(txn.occurredAt()).isEqualTo(LocalDateTime.of(2026, 12, 14, 8, 10));
            assertThat(txn.mfgDate()).isEqualTo(LocalDate.of(2026, 11, 20));
            assertThat(txn.counterpartyCode()).isEqualTo("S017");
            assertThat(txn.refNo()).isNull();
        }

        @Test
        @DisplayName("생산 투입은 수량이 감소 방향이고 빈 날짜는 null이다")
        void process_consume_negativeDelta() {
            // given
            TxnRow row = aTxnRow().txnType("PRODUCTION_CONSUME").counterparty("", "")
                    .refNo("PR-F01-20261214-001").dates("", "").qty("250").build();
            // when
            ValidTxn txn = processor.process(row);
            // then
            assertThat(txn.qtyDelta()).isEqualByComparingTo(new BigDecimal("-250"));
            assertThat(txn.mfgDate()).isNull();
            assertThat(txn.counterpartyType()).isNull();
        }

        @Test
        @DisplayName("단위 대소문자와 수량 끝자리 0이 달라도 같은 내용 해시다")
        void process_normalizedValues_sameContentHash() {
            // given
            TxnRow upper = aTxnRow().unit("KG").qty("1000.000").build();
            TxnRow lower = aTxnRow().unit("kg").qty("1000").build();
            // when / then
            assertThat(processor.process(lower).contentHash()).isEqualTo(processor.process(upper).contentHash());
            assertThat(processor.process(aTxnRow().qty("999").build()).contentHash())
                    .isNotEqualTo(processor.process(upper).contentHash());
        }
    }

    @Nested
    class 오류_코드 {

        @Test
        @DisplayName("컬럼 수가 다르면 INVALID_FORMAT")
        void process_malformed_invalidFormat() {
            assertError(aTxnRow().malformed().build(), RowErrorCode.INVALID_FORMAT);
        }

        @Test
        @DisplayName("필수 값이 없으면 MISSING_FIELD (오류 샘플 2줄)")
        void process_missingOccurredAt_missingField() {
            assertError(aTxnRow().occurredAt("").build(), RowErrorCode.MISSING_FIELD);
        }

        @Test
        @DisplayName("시각에 T와 +09:00이 없으면 INVALID_FORMAT (오류 샘플 3줄)")
        void process_timeWithoutOffset_invalidFormat() {
            assertError(aTxnRow().occurredAt("2026-12-14 09:00:00").build(), RowErrorCode.INVALID_FORMAT);
            assertError(aTxnRow().occurredAt("2026-13-40T09:00:00+09:00").build(), RowErrorCode.INVALID_FORMAT);
        }

        @Test
        @DisplayName("8종 외 유형은 UNSUPPORTED_TYPE (오류 샘플 4줄)")
        void process_unknownType_unsupportedType() {
            assertError(aTxnRow().txnType("STOCK_ADJUST").build(), RowErrorCode.UNSUPPORTED_TYPE);
        }

        @Test
        @DisplayName("행 사업장이나 거래 ID 사업장이 파일 사업장과 다르면 SITE_MISMATCH (오류 샘플 5줄)")
        void process_otherSite_siteMismatch() {
            assertError(aTxnRow().siteCode("F03").build(), RowErrorCode.SITE_MISMATCH);
            assertError(aTxnRow().txnId("D01-T000000001").build(), RowErrorCode.SITE_MISMATCH);
        }

        @Test
        @DisplayName("미등록 품목·거래 상대는 UNKNOWN_CODE (오류 샘플 7줄)")
        void process_unknownCodes_unknownCode() {
            assertError(aTxnRow().itemCode("M9999").lotNo("M9999-20261120-01").build(), RowErrorCode.UNKNOWN_CODE);
            assertError(aTxnRow().counterparty("SUPPLIER", "S999").build(), RowErrorCode.UNKNOWN_CODE);
        }

        @Test
        @DisplayName("수량은 정수부 12자리·소수 3자리까지의 숫자만 받는다")
        void process_badQty_invalidFormat() {
            assertError(aTxnRow().qty("1.2345").build(), RowErrorCode.INVALID_FORMAT);
            assertError(aTxnRow().qty("1e3").build(), RowErrorCode.INVALID_FORMAT);
            assertError(aTxnRow().qty("1234567890123").build(), RowErrorCode.INVALID_FORMAT);
            assertThat(processor.process(aTxnRow().qty("123456789012.123").build())).isNotNull();
        }

        @Test
        @DisplayName("수량이 0 이하이거나 EA인데 소수면 INVALID_QTY (오류 샘플 11·12줄)")
        void process_nonPositiveOrFractionalEa_invalidQty() {
            assertError(aTxnRow().qty("0").build(), RowErrorCode.INVALID_QTY);
            assertError(aTxnRow().qty("-10").build(), RowErrorCode.INVALID_QTY);
            assertError(product().qty("1.5").build(), RowErrorCode.INVALID_QTY);
            assertThat(processor.process(product().qty("2.000").build()).qtyDelta()).isEqualByComparingTo("2");
            assertThat(processor.process(aTxnRow().qty("1.5").build()).qtyDelta()).isEqualByComparingTo("1.5");
        }

        @Test
        @DisplayName("단위가 품목 마스터와 다르면 UNIT_MISMATCH (오류 샘플 13줄)")
        void process_unitDiffersFromMaster_unitMismatch() {
            assertError(aTxnRow().unit("EA").build(), RowErrorCode.UNIT_MISMATCH);
            assertError(product().unit("KG").build(), RowErrorCode.UNIT_MISMATCH);
        }

        private TxnRowFixtures product() {
            return aTxnRow().txnType("PRODUCTION_OUTPUT").itemType("PRODUCT").itemCode("P0123")
                    .lotNo("P0123-20261214-01").unit("EA").counterparty("", "").refNo("PR-F01-20261214-001")
                    .dates("2026-12-14", "2027-06-12");
        }

        @Test
        @DisplayName("DB 컬럼보다 긴 값은 Writer에 가기 전에 INVALID_FORMAT")
        void process_tooLong_invalidFormat() {
            assertError(aTxnRow().lotNo("M0412-" + "9".repeat(35)).build(), RowErrorCode.INVALID_FORMAT);
            assertError(aTxnRow().refNo("R".repeat(41)).build(), RowErrorCode.INVALID_FORMAT);
        }

        @Test
        @DisplayName("단위가 EA/KG가 아니거나 날짜를 읽을 수 없으면 INVALID_FORMAT")
        void process_badUnitOrDate_invalidFormat() {
            assertError(aTxnRow().unit("LB").build(), RowErrorCode.INVALID_FORMAT);
            assertError(aTxnRow().dates("2026-13-01", "2027-05-19").build(), RowErrorCode.INVALID_FORMAT);
        }

        @Test
        @DisplayName("오류가 여럿이면 명세 판정 순서상 먼저인 코드 하나만 낸다")
        void process_multipleErrors_firstInSpecOrder() {
            // 필수 값 누락(기본 컬럼)이 유형 오류보다 먼저
            assertError(aTxnRow().occurredAt("").txnType("STOCK_ADJUST").build(), RowErrorCode.MISSING_FIELD);
            // 유형 오류가 사업장 불일치보다 먼저
            assertError(aTxnRow().txnType("STOCK_ADJUST").siteCode("F03").build(), RowErrorCode.UNSUPPORTED_TYPE);
            // 사업장 불일치가 미등록 품목보다 먼저
            assertError(aTxnRow().siteCode("F03").itemCode("M9999").build(), RowErrorCode.SITE_MISMATCH);
        }

        private void assertError(TxnRow row, RowErrorCode expected) {
            assertThatThrownBy(() -> processor.process(row))
                    .isInstanceOfSatisfying(RowValidationException.class,
                            e -> assertThat(e.error().code()).isEqualTo(expected));
        }
    }
}
