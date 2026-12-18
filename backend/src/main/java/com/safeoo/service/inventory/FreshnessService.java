package com.safeoo.service.inventory;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;

import com.safeoo.dao.inventory.FreshnessMapper;

@Service
public class FreshnessService {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final FreshnessMapper mapper;

    public FreshnessService(FreshnessMapper mapper) {
        this.mapper = mapper;
    }

    public FreshnessResponse read() {
        var content = mapper.findSites().stream()
                .map(row -> new SiteFreshness(row.siteCode(), row.siteName(), row.expectedIntervalMin(),
                        inKst(row.lastFileAt()), inKst(row.lastTxnAt()), row.lastSeq(), row.missingSeq(), row.status()))
                .toList();
        var dataAsOf = content.stream().map(SiteFreshness::lastFileAt).filter(Objects::nonNull)
                .max(OffsetDateTime::compareTo).orElse(null);
        return new FreshnessResponse(content, dataAsOf);
    }

    private static OffsetDateTime inKst(LocalDateTime timestamp) {
        return timestamp == null ? null : timestamp.atZone(KST).toOffsetDateTime();
    }

    public record FreshnessResponse(List<SiteFreshness> content, OffsetDateTime dataAsOf) {}
    public record SiteFreshness(String siteCode, String siteName, int expectedIntervalMin,
                                OffsetDateTime lastFileAt, OffsetDateTime lastTxnAt, Integer lastSeq,
                                String missingSeq, String status) {}
}
