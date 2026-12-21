package com.safeoo.batch.tasklet;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RejectionActionTest {

    @Test
    @DisplayName("이미 적재를 마친 파일이 다시 오면 DB 초기화 후 넣으라고 안내한다")
    void duplicate_completed_suggestsDbReset() {
        // when
        String action = RejectionAction.duplicate("COMPLETED");
        // then
        assertThat(action).contains("이미 적재한 파일").contains("docker compose down -v");
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECEIVED", "PROCESSING", "FAILED"})
    @DisplayName("적재가 끝나지 않은 파일이 다시 보이면 앞선 적재 실패를 먼저 보라고 안내한다")
    void duplicate_notLoaded_pointsToJobHistory(String status) {
        // when
        String action = RejectionAction.duplicate(status);
        // then
        assertThat(action).contains(status).contains("Job 이력").doesNotContain("down -v");
    }

    @Test
    @DisplayName("사업장 마스터가 비어 있으면 마스터 등록을 먼저 하라고 안내한다")
    void unknownSite_noSites_suggestsMasterSeed() {
        // when
        String action = RejectionAction.unknownSite(0);
        // then
        assertThat(action).contains("site 테이블이 비어").contains("master_seed.sql");
    }

    @Test
    @DisplayName("마스터는 있는데 사업장이 없으면 폴더 이름을 확인하라고 안내한다")
    void unknownSite_sitesExist_checksFolderName() {
        // when
        String action = RejectionAction.unknownSite(25);
        // then
        assertThat(action).contains("폴더 이름").doesNotContain("master_seed.sql");
    }

    @Test
    @DisplayName("헤더 앞에 UTF-8 BOM이 있으면 편집기 저장이 원인이라고 안내한다")
    void header_withBom_mentionsEditorSave() {
        // when
        String action = RejectionAction.header("﻿txn_id,txn_type");
        // then
        assertThat(action).contains("BOM").contains("다시 생성");
    }

    @Test
    @DisplayName("BOM 없이 헤더만 다르면 컬럼 순서가 다르다고 안내한다")
    void header_withoutBom_mentionsColumnOrder() {
        // when
        String action = RejectionAction.header("id,txn_type");
        // then
        assertThat(action).contains("컬럼 순서").doesNotContain("BOM");
    }
}
