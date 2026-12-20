package com.safeoo.batch.ingest;

import java.util.Optional;

/**
 * 행 검증기 하나 = 오류 코드 하나 (docs/CONVENTIONS.md §2.3). {@link ValidateProcessor}가 {@code @Order} 순서로 실행하고
 * 처음 나온 오류 하나만 기록한다.
 *
 * <p>순서는 PROJECT_SPEC §8.2 판정 순서를 따른다. 새 검증기는 사이 번호에 넣는다.
 * <pre>
 *  50 컬럼 수       100 필수 값       200 형식          300 거래 유형
 * 400 사업장 일치  (450 유형별 사업장)
 * 500 품목 코드    (550 품목 유형, 560 LOT 형식)
 * (600 유형별 조건부 컬럼)            650 거래 상대 코드
 * 700 수량            710 단위       (720 날짜)
 * </pre>
 * 괄호는 ⑩(3-2 정합성)에서 추가할 자리.
 */
public interface RowValidator {

    Optional<RowError> validate(TxnRow row, ValidationContext context);

    /** 파일 하나를 검증할 때 필요한 것: 파일의 사업장과 마스터 코드 */
    record ValidationContext(String fileSiteCode, MasterCodes master) {
    }
}
