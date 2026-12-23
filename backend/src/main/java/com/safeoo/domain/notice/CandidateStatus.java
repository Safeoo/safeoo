package com.safeoo.domain.notice;

import java.util.Map;
import java.util.Set;

import com.safeoo.domain.InvalidStateTransitionException;

/**
 * 공고 후보 상태 {@code match_candidate.status} (PROJECT_SPEC §7.4). {@code PENDING} → {@code ACCEPTED} | {@code REJECTED}.
 * 사람(품질관리 담당자)만 전이한다. AI·배치는 {@code PENDING}으로 넣기만 한다(F06-02, F06-04).
 * 검토가 끝난 후보는 다시 바꾸지 않는다(이미 검토됨 = 409).
 */
public enum CandidateStatus {
    PENDING,
    ACCEPTED,
    REJECTED;

    private static final Map<CandidateStatus, Set<CandidateStatus>> ALLOWED = Map.of(
            PENDING, Set.of(ACCEPTED, REJECTED),
            ACCEPTED, Set.of(),
            REJECTED, Set.of());

    public CandidateStatus transitTo(CandidateStatus next) {
        if (!ALLOWED.get(this).contains(next)) {
            throw new InvalidStateTransitionException(this, next);
        }
        return next;
    }

    /** 검토 결정({@code ACCEPT}·{@code REJECT}, §10.2 요청 값)이 바꿀 상태 */
    public enum Decision {
        ACCEPT(ACCEPTED),
        REJECT(REJECTED);

        private final CandidateStatus target;

        Decision(CandidateStatus target) {
            this.target = target;
        }

        public CandidateStatus target() {
            return target;
        }
    }
}
