package com.safeoo.domain.ingest;

/** 파일 단위 오류 코드 (PROJECT_SPEC §8.2 오류 코드 표의 "파일"). */
public enum FileErrorCode {
    /** 같은 파일명·같은 해시 재전달. 등록하지 않고 로그만 */
    DUPLICATE_FILE,
    /** 같은 파일명·다른 해시 */
    FILE_CONFLICT,
    /** 파일명 형식 오류, 폴더 사업장과 파일명 사업장 불일치 */
    FILE_NAME_INVALID,
    /** {@code .done}의 rows ≠ 실제 데이터 행 수 */
    ROW_COUNT_MISMATCH,
    /** {@code .done}의 sha256 ≠ 실제 해시 */
    HASH_MISMATCH,
    /** 헤더가 컬럼 순서와 다름 */
    HEADER_INVALID
}
