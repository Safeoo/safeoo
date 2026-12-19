package com.safeoo.service.ops;

import java.util.regex.Pattern;

/**
 * Batch가 남긴 종료 메시지(스택 트레이스)에서 화면에 보일 원인 한 줄을 뽑는다.
 * 가장 안쪽 {@code Caused by}가 실제 원인이고, 없으면 첫 줄을 쓴다.
 */
final class FailureReason {

    private static final String CAUSED_BY = "Caused by: ";
    private static final Pattern EXCEPTION_CLASS = Pattern.compile("^(?:[\\w$]+\\.)+[\\w$]+: (?=\\S)");

    private FailureReason() {
    }

    static String of(String exitMessage) {
        if (exitMessage == null || exitMessage.isBlank()) {
            return null;
        }
        String reason = null;
        for (String line : exitMessage.strip().split("\\R")) {
            if (reason == null) {
                reason = line;
            } else if (line.startsWith(CAUSED_BY)) {
                reason = line.substring(CAUSED_BY.length());
            }
        }
        return EXCEPTION_CLASS.matcher(reason).replaceFirst("").strip();
    }
}
