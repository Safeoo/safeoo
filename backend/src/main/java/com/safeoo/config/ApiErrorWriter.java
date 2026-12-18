package com.safeoo.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.MediaType;

import com.safeoo.controller.ApiError;

import jakarta.servlet.http.HttpServletResponse;

/** Security 필터 단계(컨트롤러 밖)에서 공통 오류 형식으로 응답한다. 메시지는 고정 문구만 쓴다. */
final class ApiErrorWriter {

    private ApiErrorWriter() {
    }

    static void write(HttpServletResponse response, int status, String code, String message) throws IOException {
        ApiError error = ApiError.of(code, message);
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":\"" + error.code() + "\",\"message\":\"" + escape(error.message())
                + "\",\"details\":[],\"traceId\":\"" + error.traceId() + "\"}");
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
