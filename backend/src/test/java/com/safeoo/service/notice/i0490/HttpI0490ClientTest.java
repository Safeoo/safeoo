package com.safeoo.service.notice.i0490;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.SocketTimeoutException;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** 실제 I0490을 부르지 않고 fixture 응답을 HTTP로 돌려준다(CONVENTIONS §3.2). */
class HttpI0490ClientTest {

    private static final String BASE = "https://openapi.foodsafetykorea.go.kr/api";
    private static final String KEY = "test0key0abc";

    private MockRestServiceServer server;
    private HttpI0490Client client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HttpI0490Client(builder.build(), KEY);
    }

    @Test
    @DisplayName("정상 응답: https, 키·위치가 URL 경로에 들어가고 행을 돌려준다")
    void okPage() {
        server.expect(requestTo(BASE + "/" + KEY + "/I0490/json/1/1000"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(I0490Fixtures.json("page_ok_sample"), MediaType.APPLICATION_JSON));

        I0490Page page = client.fetch(1, 1000, null);

        assertThat(page.isOk()).isTrue();
        assertThat(page.rows()).hasSize(5);
        assertThat(page.totalCount()).isEqualTo(398);
        server.verify();
    }

    @Test
    @DisplayName("증분 조회는 경로 끝에 CHNG_DT=YYYYMMDD를 붙인다")
    void incremental() {
        server.expect(requestTo(BASE + "/" + KEY + "/I0490/json/1/1000/CHNG_DT=20261204"))
                .andRespond(withSuccess(I0490Fixtures.json("incremental_chng_dt_sample"), MediaType.APPLICATION_JSON));

        I0490Page page = client.fetch(1, 1000, LocalDate.of(2026, 12, 4));

        assertThat(page.rows()).hasSize(5);
        server.verify();
    }

    @Test
    @DisplayName("오류 응답은 HTTP 200에 row 키가 없다: 0건과 결과 코드로 돌려준다")
    void errorWithoutRowKey() {
        server.expect(requestTo(BASE + "/" + KEY + "/I0490/json/1/1000"))
                .andRespond(withSuccess(I0490Fixtures.json("info_100_invalid_key"), MediaType.APPLICATION_JSON));

        I0490Page page = client.fetch(1, 1000, null);

        assertThat(page.resultCode()).isEqualTo("INFO-100");
        assertThat(page.rows()).isEmpty();
        assertThat(page.totalCount()).isNull(); // total_count ""
    }

    @Test
    @DisplayName("네트워크 오류 메시지·원인 어디에도 인증키가 남지 않는다")
    void masksKeyOnIoError() {
        server.expect(requestTo(BASE + "/" + KEY + "/I0490/json/1/1000"))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> client.fetch(1, 1000, null))
                .isInstanceOf(I0490ApiException.class)
                .satisfies(e -> {
                    StringWriter trace = new StringWriter();
                    e.printStackTrace(new PrintWriter(trace));
                    assertThat(trace.toString()).doesNotContain(KEY).contains("***");
                });
    }

    @Test
    @DisplayName("인증키가 없으면 호출하지 않고 실패한다")
    void missingKey() {
        HttpI0490Client noKey = new HttpI0490Client(RestClient.builder().baseUrl(BASE).build(), " ");

        assertThatThrownBy(() -> noKey.fetch(1, 1000, null))
                .isInstanceOf(I0490ApiException.class)
                .hasMessageContaining("I0490_API_KEY");
    }
}
