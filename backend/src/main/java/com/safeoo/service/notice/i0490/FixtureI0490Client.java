package com.safeoo.service.notice.i0490;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code fixtures/i0490/responses.json}의 실제 응답을 돌려준다. 키 없는 로컬 시연용(§10.7).
 * 첫 페이지(startIdx = 1)는 지정한 케이스, 그다음 페이지는 {@code info_200_no_data}를 돌려준다.
 */
public class FixtureI0490Client implements I0490Client {

    static final String NO_DATA_CASE = "info_200_no_data";

    private final Map<String, I0490Response> cases;
    private final String firstPageCase;

    public FixtureI0490Client(Path fixturePath, String firstPageCase, JsonMapper jsonMapper) {
        this.cases = read(fixturePath, jsonMapper);
        if (!cases.containsKey(firstPageCase)) {
            throw new IllegalArgumentException("fixture에 없는 케이스: " + firstPageCase + " (있는 케이스: " + cases.keySet() + ")");
        }
        this.firstPageCase = firstPageCase;
    }

    @Override
    public I0490Page fetch(int startIdx, int endIdx, LocalDate changedSince) {
        return cases.get(startIdx == 1 ? firstPageCase : NO_DATA_CASE).toPage();
    }

    private static Map<String, I0490Response> read(Path path, JsonMapper jsonMapper) {
        if (!Files.isReadable(path)) {
            throw new IllegalStateException("I0490 fixture 파일을 읽을 수 없습니다: " + path.toAbsolutePath());
        }
        return jsonMapper.readValue(path.toFile(), new TypeReference<Map<String, I0490Response>>() { });
    }
}
