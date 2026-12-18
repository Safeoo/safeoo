package com.safeoo.domain.notice;

/** 규칙 매칭으로 찾은 후보 1건. 후보는 PENDING으로 저장하고 사람이 확정한다(§7.4). */
public record RuleMatch(long itemId, MatchMethod method, String matchedValue) {
}
