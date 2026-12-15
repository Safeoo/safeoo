package com.safeoo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
class DatabaseConnectionTest {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("앱이 PostgreSQL 18에 연결된다")
    void connectsToPostgres18() {
        Integer major = jdbcTemplate.queryForObject(
                "SELECT current_setting('server_version_num')::int / 10000", Integer.class);

        assertThat(major).isEqualTo(18);
    }

    @Test
    @DisplayName("DB 세션 시간대가 KST다")
    void sessionTimeZoneIsKst() {
        String timeZone = jdbcTemplate.queryForObject("SHOW TimeZone", String.class);

        assertThat(timeZone).isEqualTo("Asia/Seoul");
    }

    @Test
    @DisplayName("Spring Batch 메타 테이블이 만들어진다")
    void batchMetadataTablesExist() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'batch_job_instance'",
                Integer.class);

        assertThat(count).isEqualTo(1);
    }
}
