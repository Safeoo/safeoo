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
    // 사업장은 site_id를 먼저 구해 잔량 PK(site_id, lot_id)로 거른다. s.site_code로 거르면 플래너가 정렬 순서대로
    // 전체 LOT을 훑고 사업장을 맨 끝에 걸러, 잔량이 적은 사업장에서 수백 ms가 걸린다(docs/evidence/perf/02-aws-baseline.md §8).
    String FROM_BALANCES = """
            FROM inventory_balance b
            JOIN site s ON s.site_id = b.site_id
            JOIN lot l ON l.lot_id = b.lot_id
            JOIN item i ON i.item_id = l.item_id
            <where>
              <if test="filter.siteCode != null">
                AND b.site_id = (SELECT site_id FROM site WHERE site_code = #{filter.siteCode})
              </if>
              <if test="filter.itemCode != null">AND i.item_code = #{filter.itemCode}</if>
              <if test="filter.lotNo != null">AND l.lot_no = #{filter.lotNo}</if>
            """;
    String NONZERO_FILTER = """
              <if test="!filter.includeZero">AND b.qty != 0</if>
            """;
    String VISIBLE_BALANCES = FROM_BALANCES + NONZERO_FILTER + "</where>";
    String EXPIRY_FILTER = FROM_BALANCES + NONZERO_FILTER + """
              <choose>
                <when test="expired">AND l.expiry_date &lt; #{baseDate}</when>
                <otherwise>
                  AND l.expiry_date &gt;= #{baseDate}
                  AND l.expiry_date - #{baseDate} &lt;= #{days}
                </otherwise>
              </choose>
            </where>
            """;
    String LOT_COLUMNS = """
            SELECT s.site_code, i.item_code, i.name AS item_name, l.lot_id, l.lot_no,
                   b.qty, i.unit, l.mfg_date, l.expiry_date
            """;
    String GROUP_KEY = "<choose><when test='bySite'>s.site_code</when><otherwise>i.item_code</otherwise></choose>";

    @Select("<script>" + LOT_COLUMNS + VISIBLE_BALANCES + """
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

    // 그룹 수 = 보이는 잔량이 하나라도 있는 사업장·품목 수. 전체 잔량을 조인해 DISTINCT로 세지 않고,
    // 사업장(25)·품목(1,000)마다 EXISTS로 첫 행만 찾는다(로컬 100만 건: 사업장 204ms→3ms, 품목 312ms→14ms).
    String BALANCE_CONDITIONS = """
              <if test="filter.itemCode != null">AND i.item_code = #{filter.itemCode}</if>
              <if test="filter.lotNo != null">AND l.lot_no = #{filter.lotNo}</if>
            """ + NONZERO_FILTER;

    @Select("<script>" + """
            <choose>
              <when test="bySite">
                SELECT COUNT(*) FROM site s
                WHERE EXISTS (
                  SELECT 1 FROM inventory_balance b
                  JOIN lot l ON l.lot_id = b.lot_id
                  JOIN item i ON i.item_id = l.item_id
                  WHERE b.site_id = s.site_id
            """ + BALANCE_CONDITIONS + """
                )
                <if test="filter.siteCode != null">AND s.site_code = #{filter.siteCode}</if>
              </when>
              <otherwise>
                SELECT COUNT(*) FROM item i
                WHERE EXISTS (
                  SELECT 1 FROM lot l
                  JOIN inventory_balance b ON b.lot_id = l.lot_id
                  JOIN site s ON s.site_id = b.site_id
                  WHERE l.item_id = i.item_id
                  <if test="filter.siteCode != null">
                    AND b.site_id = (SELECT site_id FROM site WHERE site_code = #{filter.siteCode})
                  </if>
            """ + BALANCE_CONDITIONS + """
                )
              </otherwise>
            </choose>
            </script>
            """)
    long countSummary(@Param("filter") Filter filter, @Param("bySite") boolean bySite);

    // 품목·LOT 조건이 없으면 잔량 테이블만 본다. 잔량 행은 적재가 사업장·LOT을 확정한 뒤에만 만들어
    // 조인해도 빠지는 행이 없다(로컬 100만 건: 98ms→14ms).
    @Select("<script>" + """
            <choose>
              <when test="filter.itemCode == null and filter.lotNo == null">
                SELECT MAX(b.updated_at) FROM inventory_balance b
                <if test="filter.siteCode != null">
                  WHERE b.site_id = (SELECT site_id FROM site WHERE site_code = #{filter.siteCode})
                </if>
              </when>
              <otherwise>
                SELECT MAX(b.updated_at)
            """ + FROM_BALANCES + """
                </where>
              </otherwise>
            </choose>
            </script>
            """)
    LocalDateTime findDataAsOf(@Param("filter") Filter filter);

    @Select("<script>" + LOT_COLUMNS + EXPIRY_FILTER + """
            ORDER BY l.expiry_date <choose><when test="expired">DESC</when><otherwise>ASC</otherwise></choose>,
                     s.site_code, i.item_code, l.lot_id
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<LotBalance> findByExpiry(@Param("filter") Filter filter, @Param("baseDate") LocalDate baseDate,
                                  @Param("days") int days, @Param("expired") boolean expired,
                                  @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script> SELECT COUNT(*) " + EXPIRY_FILTER + "</script>")
    long countByExpiry(@Param("filter") Filter filter, @Param("baseDate") LocalDate baseDate,
                       @Param("days") int days, @Param("expired") boolean expired);

    String MOVEMENT_SCOPE = """
            FROM inventory_txn t
            JOIN site s ON s.site_id = t.site_id
            JOIN lot l ON l.lot_id = t.lot_id
            JOIN item i ON i.item_id = l.item_id
            <where>
              <if test="filter.siteCode != null">AND s.site_code = #{filter.siteCode}</if>
              <if test="filter.lotNo != null">AND l.lot_no = #{filter.lotNo}</if>
              <if test="filter.fromInclusive != null">AND t.occurred_at &gt;= #{filter.fromInclusive}</if>
              <if test="filter.toExclusive != null">AND t.occurred_at &lt; #{filter.toExclusive}</if>
            </where>
            """;

    @Select("<script>" + """
            SELECT t.txn_id, t.source_txn_id, s.site_code, i.item_code, l.lot_id, l.lot_no,
                   t.txn_type, t.qty_delta, i.unit, t.occurred_at
            """ + MOVEMENT_SCOPE + """
            ORDER BY t.occurred_at DESC, t.txn_id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<MovementRow> findMovements(@Param("filter") MovementFilter filter,
                                    @Param("limit") int limit, @Param("offset") long offset);

    @Select("<script> SELECT COUNT(*) AS total, MAX(t.ingested_at) AS data_as_of "
            + MOVEMENT_SCOPE + "</script>")
    MovementMetadata movementMetadata(@Param("filter") MovementFilter filter);

    record MovementFilter(String siteCode, String lotNo, LocalDateTime fromInclusive, LocalDateTime toExclusive) {}
    record MovementRow(long txnId, String sourceTxnId, String siteCode, String itemCode, long lotId,
                       String lotNo, String txnType, BigDecimal qtyDelta, String unit, LocalDateTime occurredAt) {}
    record MovementMetadata(long total, LocalDateTime dataAsOf) {}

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
