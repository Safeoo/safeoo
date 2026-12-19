package com.safeoo.batch.ingest;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 거래 파일 이름 {@code {SITE}_{yyyyMMddHHmmss}_{seq6}.csv} (PROJECT_SPEC §8.2 파일).
 *
 * @param seq 사업장별 1부터 1씩 증가하는 번호
 */
public record IngestFileName(String siteCode, String createdAt, int seq) {

    private static final Pattern NAME =
            Pattern.compile("^(F0[1-5]|D(?:0[1-9]|1\\d|20))_(\\d{14})_(\\d{6})\\.csv$");

    public static Optional<IngestFileName> parse(String fileName) {
        Matcher m = NAME.matcher(fileName);
        if (!m.matches()) {
            return Optional.empty();
        }
        return Optional.of(new IngestFileName(m.group(1), m.group(2), Integer.parseInt(m.group(3))));
    }
}
