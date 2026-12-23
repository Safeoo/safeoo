package com.safeoo.domain.recall;

import java.util.Map;
import java.util.Set;

public enum RecallCaseStatus {
    REGISTERED, IN_PROGRESS, COMPLETED, CANCELLED;

    private static final Map<RecallCaseStatus, Set<RecallCaseStatus>> ALLOWED = Map.of(
            REGISTERED, Set.of(IN_PROGRESS, CANCELLED),
            IN_PROGRESS, Set.of(COMPLETED, CANCELLED),
            COMPLETED, Set.of(),
            CANCELLED, Set.of());

    public RecallCaseStatus transitTo(RecallCaseStatus next) {
        if (!ALLOWED.get(this).contains(next)) {
            throw new IllegalStateException("허용되지 않는 회수 상태 전이: " + this + " → " + next);
        }
        return next;
    }
}
