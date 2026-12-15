package com.safeoo.service.notice.i0490;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** I0490 응답 래퍼 {@code {"I0490": {"total_count", "row", "RESULT"}}} (PROJECT_SPEC §8.5). */
@JsonIgnoreProperties(ignoreUnknown = true)
record I0490Response(@JsonProperty("I0490") Body body) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Body(
            @JsonProperty("total_count") String totalCount,
            @JsonProperty("row") List<I0490Row> rows,
            @JsonProperty("RESULT") Result result) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Result(@JsonProperty("CODE") String code, @JsonProperty("MSG") String message) {
    }

    /** 래퍼를 페이지로 바꾼다. 오류·데이터 없음 응답은 {@code row} 키가 없으므로 0건으로 본다. */
    I0490Page toPage() {
        if (body == null || body.result() == null) {
            throw new I0490ApiException("I0490 응답에 RESULT가 없습니다");
        }
        List<I0490Row> rows = body.rows() == null ? List.of() : List.copyOf(body.rows());
        return new I0490Page(body.result().code(), body.result().message(), parseCount(body.totalCount()), rows);
    }

    private static Integer parseCount(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
