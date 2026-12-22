package com.safeoo.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * I0490 연동 설정 (PROJECT_SPEC §10.7). 인증키는 {@code .env}의 {@code I0490_API_KEY}에서만 받는다.
 *
 * @param mode {@code http}: 실제 호출, {@code fixture}: {@code fixtures/i0490/responses.json}을 읽음(키 없는 로컬 시연)
 * @param fixturePath fixture 파일 경로(작업 폴더 기준). {@code Path}로 받으면 Boot가 웹 리소스 경로로 바꾸다 {@code ../}에서
 *                    시작이 실패해서 문자열로 받는다
 * @param fixtureCase fixture 모드에서 첫 페이지로 돌려줄 케이스 이름
 */
@ConfigurationProperties("safeoo.i0490")
public record I0490Properties(
        @DefaultValue("http") Mode mode,
        String apiKey,
        @DefaultValue("https://openapi.foodsafetykorea.go.kr/api") String baseUrl,
        @DefaultValue("1000") int pageSize,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("30s") Duration readTimeout,
        @DefaultValue("../fixtures/i0490/responses.json") String fixturePath,
        @DefaultValue("page_ok_sample") String fixtureCase) {

    public enum Mode { HTTP, FIXTURE }
}
