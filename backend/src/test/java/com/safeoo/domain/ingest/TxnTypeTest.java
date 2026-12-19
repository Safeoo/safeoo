package com.safeoo.domain.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TxnTypeTest {

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "MATERIAL_RECEIPT, 10",
            "PRODUCTION_CONSUME, -10",
            "PRODUCTION_OUTPUT, 10",
            "TRANSFER_OUT, -10",
            "TRANSFER_IN, 10",
            "DELIVERY, -10",
            "RETURN, 10",
            "DISPOSAL, -10"})
    @DisplayName("거래 유형마다 명세 §7.1의 증감 방향으로 수량을 바꾼다")
    void toDelta_eachType_followsSpecSign(TxnType type, BigDecimal expected) {
        // given
        BigDecimal qty = new BigDecimal("10");
        // when
        BigDecimal delta = type.toDelta(qty);
        // then
        assertThat(delta).isEqualByComparingTo(expected);
    }

    @Test
    @DisplayName("LOT를 새로 만드는 유형은 원재료 입고와 생산 산출뿐이다")
    void createsLot_onlyReceiptAndOutput() {
        assertThat(TxnType.values())
                .filteredOn(TxnType::createsLot)
                .containsExactlyInAnyOrder(TxnType.MATERIAL_RECEIPT, TxnType.PRODUCTION_OUTPUT);
    }

    @Test
    @DisplayName("8종 외 이름은 찾지 못한다")
    void find_unknownName_empty() {
        assertThat(TxnType.find("STOCK_ADJUST")).isEmpty();
        assertThat(TxnType.find("delivery")).isEmpty();
        assertThat(TxnType.find("DELIVERY")).contains(TxnType.DELIVERY);
    }
}
