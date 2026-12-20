package com.safeoo.controller;

import java.util.List;
import java.util.UUID;

/**
 * 공통 오류 응답 (PROJECT_SPEC §10.1): {@code {"code","message","details","traceId"}}.
 * traceId는 서버 로그와 화면 오류를 맞춰 보기 위한 값이다.
 */
public record ApiError(String code, String message, List<Detail> details, String traceId) {

    public record Detail(String field, String message) {}

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, List.of(), newTraceId());
    }

    public static ApiError of(String code, String message, List<Detail> details) {
        return new ApiError(code, message, details, newTraceId());
    }

    public static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
