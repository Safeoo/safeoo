package com.safeoo.domain.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.safeoo.domain.InvalidStateTransitionException;
import com.safeoo.domain.notice.CandidateStatus.Decision;

/** 기대값: PROJECT_SPEC §7.4 "후보 상태: PENDING → ACCEPTED | REJECTED (사람만 전이)" */
class CandidateStatusTest {

    @ParameterizedTest
    @DisplayName("대기 후보는 채택하거나 기각할 수 있다")
    @CsvSource({"ACCEPTED", "REJECTED"})
    void transitTo_pendingToReviewed_allowed(CandidateStatus next) {
        assertThat(CandidateStatus.PENDING.transitTo(next)).isEqualTo(next);
    }

    @ParameterizedTest
    @DisplayName("검토가 끝난 후보는 다시 바꿀 수 없고, 대기로 되돌릴 수도 없다")
    @CsvSource({
            "ACCEPTED, REJECTED", "ACCEPTED, ACCEPTED", "ACCEPTED, PENDING",
            "REJECTED, ACCEPTED", "REJECTED, REJECTED", "REJECTED, PENDING",
            "PENDING, PENDING"})
    void transitTo_forbidden_throws(CandidateStatus from, CandidateStatus next) {
        assertThatThrownBy(() -> from.transitTo(next)).isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    @DisplayName("검토 결정 ACCEPT는 채택, REJECT는 기각으로 바꾼다")
    void decision_target() {
        assertThat(Decision.ACCEPT.target()).isEqualTo(CandidateStatus.ACCEPTED);
        assertThat(Decision.REJECT.target()).isEqualTo(CandidateStatus.REJECTED);
    }
}
