package com.safeoo.service.notice.i0490;

import java.time.LocalDate;

/**
 * 식약처 I0490 외부 경계(CONVENTIONS §2.6 예외). 실제 HTTP 구현과 fixture 구현이 있다.
 */
public interface I0490Client {

    /**
     * 한 페이지를 가져온다.
     *
     * @param startIdx 시작 위치(1부터)
     * @param endIdx 끝 위치(포함). 한 번에 최대 1,000건
     * @param changedSince 이 날짜 이후 변경분만(CHNG_DT). null이면 전체
     */
    I0490Page fetch(int startIdx, int endIdx, LocalDate changedSince);
}
