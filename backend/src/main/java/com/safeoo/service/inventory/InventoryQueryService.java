package com.safeoo.service.inventory;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.safeoo.dao.inventory.InventoryMapper;
import com.safeoo.dao.inventory.InventoryMapper.Filter;
import com.safeoo.dao.inventory.InventoryMapper.LotBalance;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class InventoryQueryService {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final InventoryMapper mapper;
    private final Clock clock;

    public InventoryQueryService(InventoryMapper mapper, Clock inventoryClock) {
        this.mapper = mapper;
        this.clock = inventoryClock;
    }

    public Page<LotBalance> lots(Filter filter, int page, int size) {
        return new Page<>(mapper.findLots(filter, size, (long) page * size), page, size,
                mapper.countLots(filter), asOf(filter));
    }

    public Page<Summary> summary(Filter filter, boolean bySite, int page, int size) {
        var content = mapper.findSummary(filter, bySite, size, (long) page * size).stream().map(row -> {
            Map<String, BigDecimal> qtyByUnit = new LinkedHashMap<>();
            if (row.ea() != null) {
                qtyByUnit.put("EA", row.ea());
            }
            if (row.kg() != null) {
                qtyByUnit.put("KG", row.kg());
            }
            return new Summary(row.code(), qtyByUnit);
        }).toList();
        return new Page<>(content, page, size, mapper.countSummary(filter, bySite), asOf(filter));
    }

    public Page<LotBalance> byExpiry(String siteCode, LocalDate baseDate, int days, boolean expired,
                                     int page, int size) {
        Filter filter = new Filter(siteCode, null, null, false);
        LocalDate effectiveDate = baseDate == null ? LocalDate.now(clock) : baseDate;
        return new Page<>(mapper.findByExpiry(filter, effectiveDate, days, expired, size, (long) page * size),
                page, size, mapper.countByExpiry(filter, effectiveDate, days, expired), asOf(filter));
    }

    private OffsetDateTime asOf(Filter filter) {
        LocalDateTime updatedAt = mapper.findDataAsOf(filter);
        return updatedAt == null ? null : updatedAt.atZone(KST).toOffsetDateTime();
    }

    public record Page<T>(List<T> content, int page, int size, long total, OffsetDateTime dataAsOf) {}
    public record Summary(String code, Map<String, BigDecimal> qtyByUnit) {}
}
