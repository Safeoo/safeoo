package com.safeoo.dao.inventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface InventoryMapper {
    String FROM_BALANCES = """
            FROM inventory_balance b
            JOIN site s ON s.site_id = b.site_id
            JOIN lot l ON l.lot_id = b.lot_id
            JOIN item i ON i.item_id = l.item_id
            <where>
              <if test="filter.siteCode != null">AND s.site_code = #{filter.siteCode}</if>
              <if test="filter.itemCode != null">AND i.item_code = #{filter.itemCode}</if>
              <if test="filter.lotNo != null">AND l.lot_no = #{filter.lotNo}</if>
            """;
    String VISIBLE_BALANCES = FROM_BALANCES + """
              <if test="!filter.includeZero">AND b.qty != 0</if>
            </where>
            """;
    String GROUP_KEY = "<choose><when test='bySite'>s.site_code</when><otherwise>i.item_code</otherwise></choose>";

    @Select("<script>" + """
            SELECT s.site_code, i.item_code, i.name AS item_name, l.lot_id, l.lot_no,
                   b.qty, i.unit, l.mfg_date, l.expiry_date
            """ + VISIBLE_BALANCES + """
            ORDER BY s.site_code, i.item_code, l.lot_no, l.lot_id
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<LotBalance> findLots(@Param("filter") Filter filter, @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script> SELECT COUNT(*) " + VISIBLE_BALANCES + "</script>")
    long countLots(@Param("filter") Filter filter);

    @Select("<script> SELECT " + GROUP_KEY + " AS code," + """
            SUM(b.qty) FILTER (WHERE i.unit = 'EA') AS ea,
            SUM(b.qty) FILTER (WHERE i.unit = 'KG') AS kg
            """ + VISIBLE_BALANCES + " GROUP BY 1 ORDER BY 1 LIMIT #{limit} OFFSET #{offset} </script>")
    List<SummaryBalance> findSummary(@Param("filter") Filter filter, @Param("bySite") boolean bySite,
                                     @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script> SELECT COUNT(DISTINCT " + GROUP_KEY + ") " + VISIBLE_BALANCES + "</script>")
    long countSummary(@Param("filter") Filter filter, @Param("bySite") boolean bySite);

    @Select("<script> SELECT MAX(b.updated_at) " + FROM_BALANCES + "</where></script>")
    LocalDateTime findDataAsOf(@Param("filter") Filter filter);

    String TRANSFER_SCOPE = """
            FROM transfer t
            LEFT JOIN site origin ON origin.site_id = t.from_site_id
            LEFT JOIN site destination ON destination.site_id = t.to_site_id
            LEFT JOIN lot l ON l.lot_id = t.lot_id
            WHERE t.status IN
              <foreach item="status" collection="statuses" open="(" separator="," close=")">
                #{status}
              </foreach>
              <if test="siteCode != null">
                AND (origin.site_code = #{siteCode} OR destination.site_code = #{siteCode})
              </if>
            """;

    @Select("<script>" + """
            SELECT t.shipment_no, origin.site_code AS from_site_code, destination.site_code AS to_site_code,
                   t.lot_id, l.lot_no, t.qty_out, t.qty_in, t.out_at, t.in_at, t.status
            """ + TRANSFER_SCOPE + """
            ORDER BY t.out_at DESC NULLS LAST, t.shipment_no ASC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<TransferRow> findTransfers(@Param("siteCode") String siteCode, @Param("statuses") List<String> statuses,
                                    @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script> SELECT COUNT(*) AS total, MAX(GREATEST(t.out_at, t.in_at)) AS data_as_of "
            + TRANSFER_SCOPE + "</script>")
    TransferMetadata transferMetadata(@Param("siteCode") String siteCode, @Param("statuses") List<String> statuses);

    record TransferRow(String shipmentNo, String fromSiteCode, String toSiteCode, Long lotId, String lotNo,
                       BigDecimal qtyOut, BigDecimal qtyIn, LocalDateTime outAt, LocalDateTime inAt, String status) {}
    record TransferMetadata(long total, LocalDateTime dataAsOf) {}

    record Filter(String siteCode, String itemCode, String lotNo, boolean includeZero) {}
    record LotBalance(String siteCode, String itemCode, String itemName, long lotId, String lotNo,
                      BigDecimal qty, String unit, LocalDate mfgDate, LocalDate expiryDate) {}
    record SummaryBalance(String code, BigDecimal ea, BigDecimal kg) {}
}
