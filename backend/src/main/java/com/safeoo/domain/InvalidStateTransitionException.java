package com.safeoo.domain;

/**
 * 상태 enum의 허용 전이 표에 없는 전이 (docs/CONVENTIONS.md §2.2). API에서는 409 {@code INVALID_STATE}로 돌려준다.
 * 대상: 공고 후보, 회수 건, 차단 요청 등 {@code transitTo(next)}를 가진 상태.
 */
public class InvalidStateTransitionException extends RuntimeException {

    private final Enum<?> from;
    private final Enum<?> to;

    public InvalidStateTransitionException(Enum<?> from, Enum<?> to) {
        super(from + "에서 " + to + "(으)로 바꿀 수 없습니다");
        this.from = from;
        this.to = to;
    }

    public Enum<?> from() {
        return from;
    }

    public Enum<?> to() {
        return to;
    }
}
