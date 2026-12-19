package com.safeoo.support;

import java.util.List;

import javax.sql.DataSource;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/**
 * 적재 통합 테스트용 DB 준비. chunk가 커밋되어 {@code @Transactional} 롤백이 안 되므로 테스트 전에 비운다
 * (docs/CONVENTIONS.md §3.4). 로컬 Docker DB의 업무 테이블과 Batch 실행 이력이 지워진다.
 */
public final class IngestTestDb {

    private static final String APP_TABLES = String.join(", ", List.of(
            "inventory_txn", "inventory_balance", "lot", "lot_genealogy", "transfer",
            "ingest_file", "ingest_error", "site_feed_status",
            "site", "supplier", "customer", "item", "bom"));

    private static final String BATCH_TABLES = String.join(", ", List.of(
            "batch_step_execution_context", "batch_step_execution", "batch_job_execution_context",
            "batch_job_execution_params", "batch_job_execution", "batch_job_instance"));

    private IngestTestDb() {
    }

    /** 모두 비우고 테스트용 마스터(⑦ {@code seed/master_test.sql})를 넣는다 */
    public static void resetWithTestMaster(JdbcTemplate jdbc, DataSource dataSource) {
        jdbc.execute("TRUNCATE " + APP_TABLES + " RESTART IDENTITY CASCADE");
        jdbc.execute("TRUNCATE " + BATCH_TABLES + " CASCADE");
        new ResourceDatabasePopulator(new ClassPathResource("seed/master_test.sql")).execute(dataSource);
    }
}
