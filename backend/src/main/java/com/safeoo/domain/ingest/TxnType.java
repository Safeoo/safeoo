package com.safeoo.domain.ingest;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Optional;

/**
 * 거래 8종과 재고 증감 부호 (PROJECT_SPEC §7.1, DEC-012).
 * 유형별 사업장·대상·조건부 컬럼 규칙은 행 검증기가 맡는다(§8.2).
 */
public enum TxnType {
    MATERIAL_RECEIPT(+1, true),
    PRODUCTION_CONSUME(-1, false),
    PRODUCTION_OUTPUT(+1, true),
    TRANSFER_OUT(-1, false),
    TRANSFER_IN(+1, false),
    DELIVERY(-1, false),
    RETURN(+1, false),
    DISPOSAL(-1, false);

    private final int sign;
    private final boolean createsLot;

    TxnType(int sign, boolean createsLot) {
        this.sign = sign;
        this.createsLot = createsLot;
    }

    /** CSV의 qty(항상 &gt; 0)를 재고 증감 qty_delta로 바꾼다. 출고는 음수. */
    public BigDecimal toDelta(BigDecimal qty) {
        return sign > 0 ? qty : qty.negate();
    }

    /** LOT를 새로 만들 수 있는 유형. mfg_date·expiry_date를 항상 보낸다(§7.1 LOT 날짜). */
    public boolean createsLot() {
        return createsLot;
    }

    public static Optional<TxnType> find(String name) {
        return Arrays.stream(values()).filter(t -> t.name().equals(name)).findFirst();
    }
}
