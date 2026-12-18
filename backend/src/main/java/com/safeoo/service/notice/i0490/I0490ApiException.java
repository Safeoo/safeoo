package com.safeoo.service.notice.i0490;

/** I0490 호출 실패. 메시지에 인증키가 들어가지 않게 만든다(NFR-SEC-01). */
public class I0490ApiException extends RuntimeException {

    private final String resultCode;

    public I0490ApiException(String message) {
        this(null, message, null);
    }

    public I0490ApiException(String resultCode, String message) {
        this(resultCode, message, null);
    }

    public I0490ApiException(String resultCode, String message, Throwable cause) {
        super(resultCode == null ? message : resultCode + " " + message, cause);
        this.resultCode = resultCode;
    }

    /** I0490 결과 코드. 네트워크 오류 등 응답을 받지 못했으면 null */
    public String resultCode() {
        return resultCode;
    }
}
