package com.safeoo.service.notice.i0490;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import tools.jackson.databind.json.JsonMapper;

import com.safeoo.domain.notice.DateRange;
import com.safeoo.domain.notice.RecallNotice;

/**
 * I0490 행 → {@link RecallNotice}. 외부 값 정제는 여기서만 한다(CONVENTIONS §2.4, PROJECT_SPEC §8.5 값 품질).
 */
public final class I0490NoticeMapper {

    /** {@code 2026-12-11 17:21:34.447763} (소수 자릿수는 0~9자리 허용) */
    private static final DateTimeFormatter CRET_DTM = new DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd HH:mm:ss")
            .optionalStart().appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true).optionalEnd()
            .toFormatter();

    /**
     * 날짜 하나. {@code 2026-12-09}, {@code 2026.12.09.}, {@code 2027. 5. 21.}, {@code 20271130},
     * {@code '27.04.01.}, {@code 27.8.25}. 연월만 있는 값({@code 2012.12})은 날짜로 보지 않는다.
     */
    private static final Pattern DATE = Pattern.compile(
            "(?<!\\d)(\\d{4})\\s*[.\\-/]\\s*(\\d{1,2})\\s*[.\\-/]\\s*(\\d{1,2})(?!\\d)"
                    + "|(?<!\\d)(\\d{4})(\\d{2})(\\d{2})(?!\\d)"
                    + "|(?<![\\d.])'?(\\d{2})\\.(\\d{1,2})\\.(\\d{1,2})(?!\\d)");

    /** 바코드 원문을 나누는 구분자. 예: {@code 8809003291000, 8809003291222} */
    private static final Pattern BARCODE_SEPARATOR = Pattern.compile("[,/\\s]+");
    /** 바코드로 볼 조각: 영문·숫자만, 숫자 포함. "미표시", "무표시 제품" 등은 빠진다 */
    private static final Pattern BARCODE_TOKEN = Pattern.compile("(?=.*\\d)[0-9A-Za-z]+");

    private static final char FIELD_SEPARATOR = '\u001F';

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private I0490NoticeMapper() {
    }

    public static RecallNotice toNotice(I0490Row row) {
        String seq = blankToNull(row.rtrvldsuseSeq());
        if (seq == null) {
            throw new I0490ApiException("RTRVLDSUSE_SEQ가 없는 공고 행입니다");
        }
        return new RecallNotice(
                seq,
                blankToNull(row.prdtnm()),
                blankToNull(row.rtrvlprvns()),
                blankToNull(row.bsshnm()),
                blankToNull(row.brcdno()),
                barcodes(row.brcdno()),
                blankToNull(row.prdlstReportNo()),
                blankToNull(row.mnfdt()),
                dateRange(row.mnfdt()),
                blankToNull(row.distbtmlmt()),
                dateRange(row.distbtmlmt()),
                blankToNull(row.prdlstType()),
                blankToNull(row.rtrvlGrdcdNm()),
                createdAt(row.cretDtm()),
                contentHash(row));
    }

    /** 원문 행을 I0490 필드명 그대로 JSON으로. {@code recall_notice.raw_json}에 저장한다 */
    public static String toRawJson(I0490Row row) {
        return JSON.writeValueAsString(row);
    }

    /**
     * 저장한 원문({@code raw_json})에서 공고를 다시 만든다. 규칙 매칭·AI 요약 Step이 DB에서 공고를 읽을 때 쓴다.
     * 수집 때와 같은 변환을 거치므로 바코드·날짜 범위·해시가 수집 때와 같다.
     */
    public static RecallNotice fromRawJson(String rawJson) {
        return toNotice(JSON.readValue(rawJson, I0490Row.class));
    }

    /** 바코드 원문에서 규칙 매칭(§7.4 ①)에 쓸 값만 뽑는다. 순서 유지, 중복 제거 */
    static List<String> barcodes(String text) {
        if (blankToNull(text) == null) {
            return List.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String token : BARCODE_SEPARATOR.split(text.trim())) {
            if (BARCODE_TOKEN.matcher(token).matches()) {
                result.add(token);
            }
        }
        return List.copyOf(result);
    }

    /** 문구 안의 날짜를 모두 찾아 가장 이른 날~가장 늦은 날로 묶는다. 날짜가 없으면 null(상대 기간·"데이터없음" 등) */
    static DateRange dateRange(String text) {
        if (blankToNull(text) == null) {
            return null;
        }
        List<LocalDate> dates = new ArrayList<>();
        Matcher m = DATE.matcher(text);
        while (m.find()) {
            LocalDate date = toDate(m);
            if (date != null) {
                dates.add(date);
            }
        }
        if (dates.isEmpty()) {
            return null;
        }
        return new DateRange(
                dates.stream().min(LocalDate::compareTo).orElseThrow(),
                dates.stream().max(LocalDate::compareTo).orElseThrow());
    }

    private static LocalDate toDate(Matcher m) {
        try {
            if (m.group(1) != null) {
                return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            }
            if (m.group(4) != null) {
                return LocalDate.of(Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
            }
            return LocalDate.of(2000 + Integer.parseInt(m.group(7)), Integer.parseInt(m.group(8)), Integer.parseInt(m.group(9)));
        } catch (DateTimeException e) {
            return null; // 13월 같은 값은 날짜로 보지 않는다
        }
    }

    static LocalDateTime createdAt(String text) {
        if (blankToNull(text) == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(text.trim(), CRET_DTM);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** 원문 19개 필드를 고정 순서로 이어 SHA-256. 필드 순서·공백을 바꾸면 모든 공고가 "변경"으로 잡히니 바꾸지 않는다 */
    static String contentHash(I0490Row row) {
        StringBuilder sb = new StringBuilder();
        Stream.of(row.rtrvldsuseSeq(), row.prdtnm(), row.rtrvlprvns(), row.bsshnm(), row.addr(), row.telno(),
                        row.brcdno(), row.frmlcunit(), row.mnfdt(), row.rtrvlplandocRtrvlmthd(), row.distbtmlmt(),
                        row.prdlstType(), row.imgFilePath(), row.prdlstCd(), row.cretDtm(), row.prdlstReportNo(),
                        row.rtrvlGrdcdNm(), row.prdlstCdNm(), row.lcnsNo())
                .forEach(v -> sb.append(v == null ? "" : v).append(FIELD_SEPARATOR));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
