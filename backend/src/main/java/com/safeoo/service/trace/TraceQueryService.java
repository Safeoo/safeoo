package com.safeoo.service.trace;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.safeoo.dao.trace.TraceMapper;

@Service
@Transactional(readOnly = true)
public class TraceQueryService {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final TraceMapper mapper;
    private final Clock clock;

    public TraceQueryService(TraceMapper mapper, Clock inventoryClock) {
        this.mapper = mapper;
        this.clock = inventoryClock;
    }

    public List<Trace> trace(String lotNo, String itemCode, String direction) {
        var rows = mapper.trace(lotNo, itemCode, direction);
        if (rows.isEmpty()) {
            return List.of();
        }
        var productLotIds = rows.stream().map(TraceMapper.TraceRow::productLotId).distinct().toList();
        Map<Long, List<TraceMapper.Movement>> movements = new HashMap<>();
        for (var row : mapper.movementsForLots(productLotIds)) {
            movements.computeIfAbsent(row.productLotId(), ignored -> new ArrayList<>())
                    .add(new TraceMapper.Movement(row.shipmentNo(), row.fromSite(), row.toSite(),
                            row.qtyOut(), row.qtyIn(), row.status()));
        }
        Map<Long, List<TraceMapper.NetDelivery>> netDeliveries = new HashMap<>();
        for (var row : mapper.netDeliveriesForLots(productLotIds)) {
            netDeliveries.computeIfAbsent(row.productLotId(), ignored -> new ArrayList<>())
                    .add(new TraceMapper.NetDelivery(row.customerCode(), row.netQty()));
        }
        return rows.stream()
                .map(r -> new Trace(r.lotNo(), r.itemCode(), r.productionNo(), r.relatedLotNo(), r.relatedItemCode(),
                        r.siteCode(), r.supplierCode(), r.qtyUsed(), kst(r.occurredAt()),
                        movements.getOrDefault(r.productLotId(), List.of()),
                        netDeliveries.getOrDefault(r.productLotId(), List.of())))
                .toList();
    }

    public Page<Delivery> deliveries(String customerCode, String lotNo, LocalDate from, LocalDate to,
                                     int page, int size) {
        LocalDateTime start = from == null ? null : from.atStartOfDay();
        LocalDateTime end = to == null ? null : to.plusDays(1).atStartOfDay();
        var rows = mapper.deliveries(customerCode, lotNo, start, end, size, (long) page * size).stream()
                .map(r -> new Delivery(r.txnId(), r.sourceTxnId(), r.txnType(), r.customerCode(), r.siteCode(),
                        r.itemCode(), r.lotNo(), r.qty(), r.unit(), kst(r.occurredAt())))
                .toList();
        var metadata = mapper.deliveryMetadata(customerCode, lotNo, start, end);
        return new Page<>(rows, page, size, metadata.total(), kst(metadata.dataAsOf()));
    }

    private static OffsetDateTime kst(LocalDateTime value) {
        return value == null ? null : value.atZone(KST).toOffsetDateTime();
    }

    public record Trace(String lotNo, String itemCode, String productionNo, String relatedLotNo,
                        String relatedItemCode, String siteCode, String supplierCode,
                        BigDecimal qtyUsed, OffsetDateTime occurredAt,
                        List<TraceMapper.Movement> movements, List<TraceMapper.NetDelivery> netDeliveries) {}
    public record Delivery(long txnId, String sourceTxnId, String txnType, String customerCode, String siteCode,
                           String itemCode, String lotNo, BigDecimal qty, String unit, OffsetDateTime occurredAt) {}
    public record Page<T>(List<T> content, int page, int size, long total, OffsetDateTime dataAsOf) {}
}
