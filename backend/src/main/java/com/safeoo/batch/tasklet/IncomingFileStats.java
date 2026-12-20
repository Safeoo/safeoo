package com.safeoo.batch.tasklet;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * CSV를 한 번 읽어 SHA-256, 헤더 줄, 데이터 행 수를 함께 구한다.
 * 파일 전체를 메모리에 올리지 않아 초기 적재용 큰 파일(100만 행)도 같은 방식으로 검사한다.
 *
 * @param dataRows 헤더를 뺀 줄 수. 마지막 줄바꿈 뒤의 빈 줄은 세지 않는다(§8.2 {@code .done}의 rows)
 */
record IncomingFileStats(String sha256, String header, long dataRows) {

    private static final int HEADER_LIMIT = 4096;

    static IncomingFileStats read(Path csv) throws IOException {
        MessageDigest digest = sha256Digest();
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        boolean inHeader = true;
        long newlines = 0;
        long size = 0;
        byte last = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = Files.newInputStream(csv)) {
            int n;
            while ((n = in.read(buffer)) > 0) {
                digest.update(buffer, 0, n);
                for (int i = 0; i < n; i++) {
                    if (buffer[i] == '\n') {
                        newlines++;
                        inHeader = false;
                    } else if (inHeader && header.size() < HEADER_LIMIT) {
                        header.write(buffer[i]);
                    }
                }
                size += n;
                last = buffer[n - 1];
            }
        }
        long lines = newlines + (size > 0 && last != '\n' ? 1 : 0);
        String headerLine = header.toString(StandardCharsets.UTF_8);
        if (headerLine.endsWith("\r")) {
            headerLine = headerLine.substring(0, headerLine.length() - 1);
        }
        return new IncomingFileStats(HexFormat.of().formatHex(digest.digest()), headerLine, Math.max(0, lines - 1));
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
