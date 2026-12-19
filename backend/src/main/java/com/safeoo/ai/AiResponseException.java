package com.safeoo.ai;

/** LLM 응답이 계약(§10.4)과 맞지 않음 */
class AiResponseException extends RuntimeException {

    AiResponseException(String message) {
        super(message);
    }
}
