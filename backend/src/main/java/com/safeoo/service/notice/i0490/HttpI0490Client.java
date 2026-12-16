package com.safeoo.service.notice.i0490;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * I0490 실제 호출. URL 경로에 인증키가 들어가므로(§8.5) 예외 메시지에서 키를 가린다(§10.7).
 * 재시도는 하지 않는다. 실패하면 fetchStep을 실패시키고 같은 runDate로 재시작한다(§10.7 재시도 정책).
 */
public class HttpI0490Client implements I0490Client {

    private static final String PATH = "/{keyId}/I0490/json/{start}/{end}";
    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.BASIC_ISO_DATE;
    private static final String MASK = "***";

    private final RestClient restClient;
    private final String apiKey;

    /** @param restClient baseUrl과 타임아웃이 설정된 클라이언트 */
    public HttpI0490Client(RestClient restClient, String apiKey) {
        this.restClient = restClient;
        this.apiKey = apiKey;
    }

    @Override
    public I0490Page fetch(int startIdx, int endIdx, LocalDate changedSince) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new I0490ApiException("I0490 인증키가 없습니다(I0490_API_KEY)");
        }
        try {
            I0490Response response = changedSince == null
                    ? restClient.get().uri(PATH, apiKey, startIdx, endIdx).retrieve().body(I0490Response.class)
                    : restClient.get().uri(PATH + "/CHNG_DT={date}", apiKey, startIdx, endIdx,
                            YYYYMMDD.format(changedSince)).retrieve().body(I0490Response.class);
            if (response == null) {
                throw new I0490ApiException("I0490 응답 본문이 비어 있습니다");
            }
            return response.toPage();
        } catch (RestClientException e) {
            throw new I0490ApiException(null, "I0490 호출 실패: " + mask(e.getMessage()), new MaskedCause(e, mask(e.getMessage())));
        }
    }

    private String mask(String text) {
        if (text == null || apiKey == null || apiKey.isBlank()) {
            return text;
        }
        return text.replace(apiKey, MASK);
    }

    /** 원래 예외의 종류와 스택은 남기고 메시지의 키만 가린 원인 예외 */
    private static final class MaskedCause extends RuntimeException {
        MaskedCause(RestClientException original, String maskedMessage) {
            super(original.getClass().getName() + ": " + maskedMessage, null, false, true);
            setStackTrace(original.getStackTrace());
        }
    }
}
