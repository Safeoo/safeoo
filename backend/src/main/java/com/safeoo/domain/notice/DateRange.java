package com.safeoo.domain.notice;

import java.time.LocalDate;

/** 공고의 제조일자·소비기한에서 읽어낸 날짜 범위. 날짜가 하나면 시작과 끝이 같다. */
public record DateRange(LocalDate start, LocalDate end) {

    public DateRange {
        if (start == null || end == null || start.isAfter(end)) {
            throw new IllegalArgumentException("잘못된 날짜 범위: " + start + " ~ " + end);
        }
    }
}
