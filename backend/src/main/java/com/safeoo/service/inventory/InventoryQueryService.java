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
import com.safeoo.dao.inventory.InventoryMapper.MovementFilter;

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

    public Page<Movement> movements(String siteCode, String lotNo, LocalDate from, LocalDate to,
                                    int page, int size) {
        var filter = new MovementFilter(siteCode, lotNo, from == null ? null : from.atStartOfDay(),
                to == null ? null : to.plusDays(1).atStartOfDay());
        var content = mapper.findMovements(filter, size, (long) page * size).stream()
                .map(row -> new Movement(row.txnId(), row.sourceTxnId(), row.siteCode(), row.itemCode(),
                        row.lotId(), row.lotNo(), row.txnType(), row.qtyDelta(), row.unit(), inKst(row.occurredAt())))
                .toList();
        var metadata = mapper.movementMetadata(filter);
        return new Page<>(content, page, size, metadata.total(), inKst(metadata.dataAsOf()));
    }

    public Page<Transfer> transfers(String siteCode, List<String> statuses, int page, int size) {
        var content = mapper.findTransfers(siteCode, statuses, size, (long) page * size).stream()
                .map(row -> new Transfer(row.shipmentNo(), row.fromSiteCode(), row.toSiteCode(), row.lotId(),
                        row.lotNo(), row.qtyOut(), row.qtyIn(), inKst(row.outAt()), inKst(row.inAt()), row.status()))
                .toList();
        var metadata = mapper.transferMetadata(siteCode, statuses);
        return new Page<>(content, page, size, metadata.total(), inKst(metadata.dataAsOf()));
    }

    private OffsetDateTime asOf(Filter filter) {
        return inKst(mapper.findDataAsOf(filter));
    }

    private static OffsetDateTime inKst(LocalDateTime timestamp) {
        return timestamp == null ? null : timestamp.atZone(KST).toOffsetDateTime();
    }

    public record Movement(long txnId, String sourceTxnId, String siteCode, String itemCode, long lotId,
                           String lotNo, String txnType, BigDecimal qtyDelta, String unit, OffsetDateTime occurredAt) {}

    public record Transfer(String shipmentNo, String fromSiteCode, String toSiteCode, Long lotId, String lotNo,
                           BigDecimal qtyOut, BigDecimal qtyIn, OffsetDateTime outAt, OffsetDateTime inAt,
                           String status) {}

    public record Page<T>(List<T> content, int page, int size, long total, OffsetDateTime dataAsOf) {}
    public record Summary(String code, Map<String, BigDecimal> qtyByUnit) {}
}
