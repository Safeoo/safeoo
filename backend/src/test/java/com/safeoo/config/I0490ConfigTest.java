package com.safeoo.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.safeoo.service.notice.i0490.FixtureI0490Client;
import com.safeoo.service.notice.i0490.HttpI0490Client;

class I0490ConfigTest {

    private static I0490Properties properties(I0490Properties.Mode mode, String apiKey) {
        return new I0490Properties(mode, apiKey, "https://openapi.foodsafetykorea.go.kr/api", 1000,
                Duration.ofSeconds(5), Duration.ofSeconds(30), Path.of("../fixtures/i0490/responses.json"), "page_ok_sample");
    }

    @Test
    @DisplayName("http 모드는 키가 없어도 빈을 만든다(호출할 때 실패)")
    void httpModeWithoutKey() {
        assertThat(new I0490Config().i0490Client(properties(I0490Properties.Mode.HTTP, null)))
                .isInstanceOf(HttpI0490Client.class);
    }

    @Test
    @DisplayName("fixture 모드는 fixture 파일을 읽는다")
    void fixtureMode() {
        assertThat(new I0490Config().i0490Client(properties(I0490Properties.Mode.FIXTURE, null)))
                .isInstanceOf(FixtureI0490Client.class);
    }
}
