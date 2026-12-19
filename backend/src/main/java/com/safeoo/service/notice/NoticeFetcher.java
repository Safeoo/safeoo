package com.safeoo.service.notice;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.safeoo.config.I0490Properties;
import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.service.notice.i0490.I0490ApiException;
import com.safeoo.service.notice.i0490.I0490Client;
import com.safeoo.service.notice.i0490.I0490NoticeMapper;
import com.safeoo.service.notice.i0490.I0490Page;

/**
 * I0490 페이지 루프 (F05-01, PROJECT_SPEC §8.5). recallNoticeJob의 fetchStep이 부른다.
 * <ul>
 *   <li>{@code total_count}는 실제보다 1 작게 오므로 끝 판단에 쓰지 않는다. 받은 행 수 &lt; 페이지 크기이거나 INFO-200이면 끝.</li>
 *   <li>INFO-000·INFO-200 외 결과 코드(INFO-700 포함)는 예외로 Step을 실패시킨다.</li>
 *   <li>행 순서에 기대지 않는다. 같은 공고가 두 번 오면 나중 것을 남긴다(자연키 upsert와 같은 결과).</li>
 * </ul>
 */
@Service
public class NoticeFetcher {

    /** 전체 데이터가 약 400건이라 1,000건 페이지로 1~2번이면 끝난다. 이 횟수를 넘으면 루프 이상으로 본다 */
    static final int MAX_PAGES = 50;

    private final I0490Client client;
    private final int pageSize;

    @Autowired
    public NoticeFetcher(I0490Client client, I0490Properties properties) {
        this(client, properties.pageSize());
    }

    NoticeFetcher(I0490Client client, int pageSize) {
        if (pageSize < 1 || pageSize > 1000) {
            throw new IllegalArgumentException("I0490 페이지 크기는 1~1000: " + pageSize);
        }
        this.client = client;
        this.pageSize = pageSize;
    }

    /**
     * @param changedSince 증분 기준일(CHNG_DT, 7일 이내). null이면 전체
     */
    public FetchResult fetch(LocalDate changedSince) {
        List<RecallNotice> notices = new ArrayList<>();
        Map<String, String> rawJson = new LinkedHashMap<>();
        int receivedRows = 0;
        int start = 1;
        for (int page = 1; page <= MAX_PAGES; page++) {
            I0490Page result = client.fetch(start, start + pageSize - 1, changedSince);
            if (result.isNoData()) {
                return new FetchResult(dedupe(notices), receivedRows, page, rawJson);
            }
            if (!result.isOk()) {
                throw new I0490ApiException(result.resultCode(), result.message());
            }
            receivedRows += result.rows().size();
            result.rows().forEach(row -> {
                RecallNotice notice = I0490NoticeMapper.toNotice(row);
                notices.add(notice);
                rawJson.put(notice.rtrvldsuseSeq(), I0490NoticeMapper.toRawJson(row));
            });
            if (result.rows().size() < pageSize) {
                return new FetchResult(dedupe(notices), receivedRows, page, rawJson);
            }
            start += pageSize;
        }
        throw new I0490ApiException("I0490 페이지 루프가 " + MAX_PAGES + "페이지를 넘었습니다");
    }

    private static List<RecallNotice> dedupe(List<RecallNotice> notices) {
        Map<String, RecallNotice> bySeq = new LinkedHashMap<>();
        notices.forEach(n -> {
            bySeq.remove(n.rtrvldsuseSeq());
            bySeq.put(n.rtrvldsuseSeq(), n);
        });
        return List.copyOf(bySeq.values());
    }

    /**
     * @param notices 자연키 기준으로 중복을 뺀 공고
     * @param receivedRows 받은 행 수(수집 건수 지표, §8.5)
     * @param pages 호출한 페이지 수
     */
    /** @param rawJsonBySeq 공고별 원문 JSON. 같은 공고가 여러 번 오면 {@code notices}와 같이 나중 행 */
    public record FetchResult(List<RecallNotice> notices, int receivedRows, int pages, Map<String, String> rawJsonBySeq) {

        public FetchResult {
            notices = List.copyOf(notices);
            rawJsonBySeq = Map.copyOf(rawJsonBySeq);
        }

        public String rawJson(String rtrvldsuseSeq) {
            return rawJsonBySeq.get(rtrvldsuseSeq);
        }
    }
}
