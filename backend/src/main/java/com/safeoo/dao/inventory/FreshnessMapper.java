package com.safeoo.dao.inventory;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface FreshnessMapper {
    @Select("""
            SELECT s.site_code, s.name AS site_name, s.expected_interval_min,
                   f.last_file_at, f.last_txn_at, f.last_seq, f.missing_seq,
                   CASE
                     WHEN f.last_file_at IS NULL THEN 'NO_DATA'
                     WHEN (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul') - f.last_file_at
                          > s.expected_interval_min * INTERVAL '2 minutes' THEN 'STALE'
                     ELSE 'FRESH'
                   END AS status
            FROM site s
            LEFT JOIN site_feed_status f ON f.site_id = s.site_id
            ORDER BY s.site_code
            """)
    List<SiteFeed> findSites();

    record SiteFeed(String siteCode, String siteName, int expectedIntervalMin,
                    LocalDateTime lastFileAt, LocalDateTime lastTxnAt, Integer lastSeq,
                    String missingSeq, String status) {}
}
