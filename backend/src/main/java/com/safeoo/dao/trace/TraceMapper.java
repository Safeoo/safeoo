package com.safeoo.dao.trace;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface TraceMapper {
    @Select("""
            <script>
            SELECT base.lot_no, base_item.item_code, g.production_no, related.lot_no AS related_lot_no,
                   related_item.item_code AS related_item_code, s.site_code, sup.supplier_code,
                   g.qty_used,
                   (SELECT MIN(tx.occurred_at) FROM inventory_txn tx
                    WHERE tx.lot_id = related.lot_id
                      AND tx.txn_type IN ('MATERIAL_RECEIPT','PRODUCTION_OUTPUT')) AS occurred_at
            FROM lot base
            JOIN item base_item ON base_item.item_id = base.item_id
            JOIN lot_genealogy g ON <choose><when test="direction == 'backward'">g.product_lot_id = base.lot_id</when><otherwise>g.material_lot_id = base.lot_id</otherwise></choose>
            JOIN lot related ON related.lot_id = <choose><when test="direction == 'backward'">g.material_lot_id</when><otherwise>g.product_lot_id</otherwise></choose>
            JOIN item related_item ON related_item.item_id = related.item_id
            LEFT JOIN site s ON s.site_id = g.site_id
            LEFT JOIN supplier sup ON sup.supplier_id = related_item.supplier_id
            WHERE base.lot_no = #{lotNo}
              <if test="itemCode != null and itemCode != ''">AND base_item.item_code = #{itemCode}</if>
            ORDER BY g.production_no, related.lot_no
            </script>
            """)
    List<TraceRow> trace(@Param("lotNo") String lotNo, @Param("itemCode") String itemCode,
                         @Param("direction") String direction);

    String DELIVERY_SCOPE = """
            FROM inventory_txn t
            JOIN lot l ON l.lot_id = t.lot_id
            JOIN item i ON i.item_id = l.item_id
            JOIN site s ON s.site_id = t.site_id
            WHERE t.txn_type IN ('DELIVERY','RETURN')
              AND t.counterparty_type = 'CUSTOMER'
              <if test="customerCode != null and customerCode != ''">AND t.counterparty_code = #{customerCode}</if>
              <if test="lotNo != null and lotNo != ''">AND l.lot_no = #{lotNo}</if>
              <if test="from != null">AND t.occurred_at &gt;= #{from}</if>
              <if test="to != null">AND t.occurred_at &lt; #{to}</if>
            """;

    @Select("<script>SELECT t.txn_id, t.source_txn_id, t.txn_type, t.counterparty_code AS customer_code, "
            + "s.site_code, i.item_code, l.lot_no, t.qty_delta, i.unit, t.occurred_at "
            + DELIVERY_SCOPE + " ORDER BY t.occurred_at DESC, t.txn_id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<DeliveryRow> deliveries(@Param("customerCode") String customerCode, @Param("lotNo") String lotNo,
                                 @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                                 @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script>SELECT COUNT(*) AS total, MAX(t.ingested_at) AS data_as_of " + DELIVERY_SCOPE + "</script>")
    DeliveryMetadata deliveryMetadata(@Param("customerCode") String customerCode, @Param("lotNo") String lotNo,
                                      @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    record TraceRow(String lotNo, String itemCode, String productionNo, String relatedLotNo,
                    String relatedItemCode, String siteCode, String supplierCode,
                    BigDecimal qtyUsed, LocalDateTime occurredAt) {}
    record DeliveryRow(long txnId, String sourceTxnId, String txnType, String customerCode, String siteCode,
                       String itemCode, String lotNo, BigDecimal qty, String unit, LocalDateTime occurredAt) {}
    record DeliveryMetadata(long total, LocalDateTime dataAsOf) {}
}
