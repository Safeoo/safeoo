package com.safeoo.batch.tasklet;

import java.util.Set;

import com.safeoo.domain.ingest.IngestFileStatus;

/**
 * 거부한 파일마다 운영자가 할 일을 한 문장으로 알려 준다. {@link FileScanTasklet}의 거부 로그에만 쓴다.
 *
 * <p>거부 코드만으로는 원인을 알기 어렵다. 예를 들어 DUPLICATE_FILE은 "DB를 초기화하지 않고 같은 파일을 다시 넣음"일 수도,
 * "적재가 실패해 inbox에 남은 파일을 다음 스캔이 다시 봄"일 수도 있다. 시연 준비에서 자주 나온 원인을 기준으로 나눈다.
 */
final class RejectionAction {

    /** 등록은 됐지만 적재가 끝나지 않은 상태. 이 상태의 파일이 다시 보이면 앞선 적재가 실패한 것이다 */
    private static final Set<String> NOT_LOADED = Set.of(IngestFileStatus.RECEIVED.name(),
            IngestFileStatus.PROCESSING.name(), IngestFileStatus.FAILED.name());
    private static final char BOM = '﻿';

    private RejectionAction() {
    }

    /** @param existingStatus 같은 이름으로 이미 등록된 파일의 상태 */
    static String duplicate(String existingStatus) {
        if (NOT_LOADED.contains(existingStatus)) {
            return "등록은 됐지만 적재가 끝나지 않은 파일(" + existingStatus + ")입니다. "
                    + "운영 > Job 이력에서 이 파일의 적재 실패 원인을 먼저 확인하세요";
        }
        return "이미 적재한 파일을 다시 넣었습니다. 처음부터 다시 적재하려면 DB를 초기화(docker compose down -v)한 뒤 넣으세요";
    }

    static String conflict() {
        return "같은 이름의 다른 내용 파일이 이미 등록돼 있습니다. "
                + "생성 옵션(--rows, --seed)을 바꿔 다시 만든 파일을 DB 초기화 없이 넣었는지 확인하세요";
    }

    /** @param registeredSites 마스터에 등록된 사업장 수 */
    static String unknownSite(int registeredSites) {
        if (registeredSites == 0) {
            return "site 테이블이 비어 있습니다. 마스터 데이터(master_seed.sql)를 먼저 등록한 뒤 파일을 넣으세요";
        }
        return "마스터에 없는 사업장 폴더입니다. inbox 아래 폴더 이름이 사업장 코드(F01, D01 …)인지 확인하세요";
    }

    static String fileName() {
        return "파일명은 {사업장}_{yyyyMMddHHmmss}_{순번6자리}.csv이고, 파일명의 사업장이 폴더 이름과 같아야 합니다";
    }

    /** @param actualHeader 파일의 첫 줄 */
    static String header(String actualHeader) {
        if (!actualHeader.isEmpty() && actualHeader.charAt(0) == BOM) {
            return "헤더 앞에 UTF-8 BOM이 있습니다. 엑셀 등으로 CSV를 열어 저장하면 붙습니다. 시뮬레이터로 다시 생성하세요";
        }
        return "CSV 첫 줄이 계약의 컬럼 순서와 다릅니다. 직접 편집하지 말고 시뮬레이터로 다시 생성하세요";
    }

    /** {@code .done}과 CSV가 맞지 않는다: 행 수, 해시, {@code .done} 형식 */
    static String changedAfterWrite() {
        return "생성 뒤 CSV나 .done이 바뀌었습니다(편집기로 열어 저장, 줄바꿈 변환, 복사 중단). "
                + "CSV를 열어 저장하지 말고 시뮬레이터로 다시 생성하세요";
    }
}
