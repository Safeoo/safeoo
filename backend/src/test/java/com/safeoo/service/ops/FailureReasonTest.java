package com.safeoo.service.ops;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FailureReasonTest {

    @Test
    @DisplayName("스택 트레이스에서는 가장 안쪽 원인의 메시지만 남긴다")
    void of_nestedCauses_returnsInnermostMessage() {
        String trace = """
                org.springframework.batch.core.step.FatalStepExecutionException: Unable to process chunk
                \tat org.springframework.batch.core.Step.execute(Step.java:10)
                Caused by: java.lang.IllegalStateException: 중간 오류
                \tat com.safeoo.A.b(A.java:1)
                Caused by: org.postgresql.util.PSQLException: 연결이 끊어졌습니다: db
                \t... 5 more
                """;
        assertThat(FailureReason.of(trace)).isEqualTo("연결이 끊어졌습니다: db");
    }

    @Test
    @DisplayName("원인이 하나면 첫 줄을 쓰고, 메시지가 없는 예외는 예외 이름을 남긴다")
    void of_singleException_returnsFirstLine() {
        assertThat(FailureReason.of("java.lang.IllegalStateException: 파일 없음\n\tat a.B.c(B.java:1)"))
                .isEqualTo("파일 없음");
        assertThat(FailureReason.of("java.lang.NullPointerException\n\tat a.B.c(B.java:1)"))
                .isEqualTo("java.lang.NullPointerException");
    }

    @Test
    @DisplayName("우리가 남긴 한 줄 메시지는 그대로 둔다")
    void of_plainMessage_unchanged() {
        assertThat(FailureReason.of("HASH_MISMATCH: 해시가 다릅니다")).isEqualTo("HASH_MISMATCH: 해시가 다릅니다");
    }

    @Test
    @DisplayName("성공한 실행처럼 메시지가 비어 있으면 원인이 없다")
    void of_blank_returnsNull() {
        assertThat(FailureReason.of(null)).isNull();
        assertThat(FailureReason.of("")).isNull();
    }
}
