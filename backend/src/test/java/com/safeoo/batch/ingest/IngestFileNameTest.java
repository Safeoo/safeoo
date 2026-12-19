package com.safeoo.batch.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IngestFileNameTest {

    @Test
    @DisplayName("명세 형식의 파일명에서 사업장과 seq를 읽는다")
    void parse_validName_readsSiteAndSeq() {
        assertThat(IngestFileName.parse("F01_20261214093000_000123.csv"))
                .contains(new IngestFileName("F01", "20261214093000", 123));
        assertThat(IngestFileName.parse("D20_20261214093000_000001.csv"))
                .contains(new IngestFileName("D20", "20261214093000", 1));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "F06_20261214093000_000001.csv",   // 공장은 F01~F05
            "D21_20261214093000_000001.csv",   // 물류센터는 D01~D20
            "F01_2026121409300_000001.csv",    // 시각 13자리
            "F01_20261214093000_00001.csv",    // seq 5자리
            "F01_20261214093000_000001.CSV",
            "F01_20261214093000_000001.csv.tmp",
            "f01_20261214093000_000001.csv"})
    @DisplayName("형식이 다른 파일명은 읽지 않는다")
    void parse_invalidName_empty(String name) {
        assertThat(IngestFileName.parse(name)).isEmpty();
    }
}
