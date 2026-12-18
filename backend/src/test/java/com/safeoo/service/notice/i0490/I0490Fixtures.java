package com.safeoo.service.notice.i0490;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 테스트용: {@code fixtures/i0490/responses.json}(실제 응답)을 읽는다. Gradle 테스트 작업 폴더는 backend/ */
public final class I0490Fixtures {

    public static final Path PATH = Path.of("../fixtures/i0490/responses.json");
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private I0490Fixtures() {
    }

    public static JsonMapper mapper() {
        return MAPPER;
    }

    /** 케이스 하나의 원문 JSON (HTTP 응답 본문으로 쓴다) */
    public static String json(String caseName) {
        JsonNode node = MAPPER.readTree(PATH.toFile()).get(caseName);
        if (node == null) {
            throw new IllegalArgumentException("fixture에 없는 케이스: " + caseName);
        }
        return MAPPER.writeValueAsString(node);
    }

    public static I0490Page page(String caseName) {
        Map<String, I0490Response> cases = MAPPER.readValue(PATH.toFile(), new TypeReference<Map<String, I0490Response>>() { });
        return cases.get(caseName).toPage();
    }

    public static List<I0490Row> rows(String caseName) {
        return page(caseName).rows();
    }

    public static I0490Row row(String caseName, String rtrvldsuseSeq) {
        return rows(caseName).stream()
                .filter(r -> rtrvldsuseSeq.equals(r.rtrvldsuseSeq()))
                .findFirst()
                .orElseThrow();
    }
}
