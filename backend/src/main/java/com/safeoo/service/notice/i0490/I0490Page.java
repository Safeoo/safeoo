package com.safeoo.service.notice.i0490;

import java.util.List;

/**
 * I0490 한 번 호출한 결과. 결과 코드 판단은 호출하는 쪽({@code NoticeFetcher})이 한다.
 *
 * @param totalCount 응답의 {@code total_count}. 실제 행 수보다 1 작게 오므로(§8.5) 페이지 종료 판단에 쓰지 않는다. 빈 값이면 null
 */
public record I0490Page(String resultCode, String message, Integer totalCount, List<I0490Row> rows) {

    public static final String OK = "INFO-000";
    public static final String NO_DATA = "INFO-200";

    public boolean isOk() {
        return OK.equals(resultCode);
    }

    public boolean isNoData() {
        return NO_DATA.equals(resultCode);
    }
}
