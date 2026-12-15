package com.safeoo.domain.notice;

/** 후보를 찾은 방법 (PROJECT_SPEC §8.3 {@code match_candidate.method}) */
public enum MatchMethod {
    RULE_BARCODE,
    RULE_REPORT_NO,
    AI,
    MANUAL
}
