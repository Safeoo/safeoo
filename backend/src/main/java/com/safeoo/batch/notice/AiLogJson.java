package com.safeoo.batch.notice;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** {@code ai_call_log}의 jsonb 칸에 넣을 값 */
final class AiLogJson {

    private AiLogJson() {
    }

    /** JSON이면 그대로, JSON이 아닌 응답(스키마 위반 등)은 원문을 남기도록 JSON 문자열로 감싼다 */
    static String asJson(JsonMapper jsonMapper, String text) {
        if (text == null) {
            return null;
        }
        try {
            jsonMapper.readTree(text);
            return text;
        } catch (JacksonException e) {
            return jsonMapper.writeValueAsString(text);
        }
    }
}
