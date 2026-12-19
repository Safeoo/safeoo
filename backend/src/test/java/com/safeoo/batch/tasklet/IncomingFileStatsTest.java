package com.safeoo.batch.tasklet;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IncomingFileStatsTest {

    @TempDir
    Path dir;

    @Test
    @DisplayName("마지막 줄바꿈이 있든 없든 헤더를 뺀 데이터 행 수가 같다")
    void read_trailingNewlineOrNot_sameRowCount() throws Exception {
        assertThat(stats("h\na\nb\n").dataRows()).isEqualTo(2);
        assertThat(stats("h\na\nb").dataRows()).isEqualTo(2);
        assertThat(stats("h\n").dataRows()).isZero();
        assertThat(stats("").dataRows()).isZero();
    }

    @Test
    @DisplayName("CRLF 파일도 헤더 줄 끝의 CR을 빼고 읽는다")
    void read_crlf_headerWithoutCr() throws Exception {
        IncomingFileStats stats = stats("txn_id,txn_type\r\na,b\r\n");
        assertThat(stats.header()).isEqualTo("txn_id,txn_type");
        assertThat(stats.dataRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("해시는 파일 바이트 전체의 SHA-256 소문자 16진수다")
    void read_sha256_ofWholeFile() throws Exception {
        String content = "h\n" + "row\n".repeat(50_000);   // 버퍼(64KB)보다 큰 파일
        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));

        IncomingFileStats stats = stats(content);

        assertThat(stats.sha256()).isEqualTo(expected);
        assertThat(stats.dataRows()).isEqualTo(50_000);
    }

    private IncomingFileStats stats(String content) throws Exception {
        Path file = dir.resolve("f.csv");
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return IncomingFileStats.read(file);
    }
}
