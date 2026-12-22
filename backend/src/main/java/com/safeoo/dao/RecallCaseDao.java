package com.safeoo.dao;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 회수 건의 원천 LOT·잔량·납품 집계는 원장과 계보 SQL에서 계산한다. */
@Repository
public class RecallCaseDao {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public RecallCaseDao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    public record Notice(long id, String rawJson) {}
    public record Candidate(long id, long itemId, String itemType, String status) {}
    public record CandidateLot(long lotId, long candidateId, String lotNo, LocalDate mfgDate, LocalDate expiryDate) {}
    public record CaseRow(long caseId, long noticeId, String status, LocalDateTime createdAt, LocalDateTime closedAt) {}
    public record LotRow(long lotId, String lotNo, String itemCode, boolean selected, long sourceCandidateId) {}
    public record StockRow(long lotId, String siteCode, BigDecimal qty) {}
    public record TargetRow(long targetId, String targetType, String targetCode, long lotId,
                            BigDecimal shippedQty, BigDecimal confirmedReturnedQty, boolean selected) {}
    public record BlockRow(long requestId, String siteCode, long lotId, String status, String message) {}

    public Notice lockNotice(long noticeId) {
        return jdbc.query("SELECT notice_id, raw_json::text FROM recall_notice WHERE notice_id = ? FOR UPDATE",
                (rs, n) -> new Notice(rs.getLong(1), rs.getString(2)), noticeId).stream().findFirst().orElse(null);
    }

    public List<Candidate> candidates(long noticeId, List<Long> candidateIds) {
        if (candidateIds.isEmpty()) return List.of();
        return named.query("""
                SELECT c.candidate_id, c.item_id, i.item_type, c.status
                FROM match_candidate c JOIN item i ON i.item_id = c.item_id
                WHERE c.notice_id = :noticeId AND c.candidate_id IN (:ids)
                ORDER BY c.candidate_id
                """, new MapSqlParameterSource("noticeId", noticeId).addValue("ids", candidateIds),
                (rs, n) -> new Candidate(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4)));
    }

    public boolean existsForNotice(long noticeId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM recall_case WHERE notice_id = ?)", Boolean.class, noticeId));
    }

    public long insertCase(long noticeId, int userId, LocalDateTime now) {
        return jdbc.queryForObject("""
                INSERT INTO recall_case(notice_id, status, created_by, created_at)
                VALUES (?, 'REGISTERED', ?, ?) RETURNING case_id
                """, Long.class, noticeId, userId, now);
    }

    public List<CandidateLot> lotsForCandidate(Candidate candidate) {
        String sql = "MATERIAL".equals(candidate.itemType()) ? """
                SELECT DISTINCT p.lot_id, p.lot_no, p.mfg_date, p.expiry_date
                FROM lot m JOIN lot_genealogy g ON g.material_lot_id = m.lot_id
                JOIN lot p ON p.lot_id = g.product_lot_id
                WHERE m.item_id = ? ORDER BY p.lot_no, p.lot_id
                """ : """
                SELECT lot_id, lot_no, mfg_date, expiry_date
                FROM lot WHERE item_id = ? ORDER BY lot_no, lot_id
                """;
        return jdbc.query(sql, (rs, n) -> new CandidateLot(rs.getLong(1), candidate.id(), rs.getString(2),
                localDate(rs.getDate(3)), localDate(rs.getDate(4))), candidate.itemId());
    }

    public void insertLot(long caseId, CandidateLot lot, boolean selected) {
        jdbc.update("""
                INSERT INTO recall_case_lot(case_id, lot_id, source_candidate_id, selected)
                VALUES (?, ?, ?, ?) ON CONFLICT (case_id, lot_id) DO NOTHING
                """, caseId, lot.lotId(), lot.candidateId(), selected);
    }

    public CaseRow lockCase(long caseId) {
        return jdbc.query("SELECT case_id, notice_id, status, created_at, closed_at FROM recall_case WHERE case_id = ? FOR UPDATE",
                (rs, n) -> caseRow(rs), caseId).stream().findFirst().orElse(null);
    }

    public CaseRow findCase(long caseId) {
        return jdbc.query("SELECT case_id, notice_id, status, created_at, closed_at FROM recall_case WHERE case_id = ?",
                (rs, n) -> caseRow(rs), caseId).stream().findFirst().orElse(null);
    }

    public List<CaseRow> listCases(int size, long offset) {
        return jdbc.query("""
                SELECT case_id, notice_id, status, created_at, closed_at FROM recall_case
                ORDER BY created_at DESC, case_id DESC LIMIT ? OFFSET ?
                """, (rs, n) -> caseRow(rs), size, offset);
    }

    public long countCases() {
        return jdbc.queryForObject("SELECT count(*) FROM recall_case", Long.class);
    }

    public LocalDateTime latestCaseAt() {
        return jdbc.queryForObject("SELECT MAX(created_at) FROM recall_case", LocalDateTime.class);
    }

    public List<LotRow> lots(long caseId) {
        return jdbc.query("""
                SELECT c.lot_id, l.lot_no, i.item_code, c.selected, c.source_candidate_id
                FROM recall_case_lot c JOIN lot l ON l.lot_id = c.lot_id JOIN item i ON i.item_id = l.item_id
                WHERE c.case_id = ? ORDER BY l.lot_no, l.lot_id
                """, (rs, n) -> new LotRow(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getBoolean(4), rs.getLong(5)), caseId);
    }

    public List<StockRow> stock(long caseId) {
        return jdbc.query("""
                SELECT b.lot_id, s.site_code, b.qty
                FROM recall_case_lot c JOIN inventory_balance b ON b.lot_id = c.lot_id
                JOIN site s ON s.site_id = b.site_id
                WHERE c.case_id = ? AND c.selected AND b.qty > 0
                ORDER BY b.lot_id, s.site_code
                """, (rs, n) -> new StockRow(rs.getLong(1), rs.getString(2), rs.getBigDecimal(3)), caseId);
    }

    public List<TargetRow> targets(long caseId) {
        return jdbc.query("""
                SELECT t.target_id, t.target_type, t.target_code, t.lot_id, t.shipped_qty, t.confirmed_returned_qty,
                       l.selected
                FROM recall_case_target t JOIN recall_case_lot l ON l.case_id = t.case_id AND l.lot_id = t.lot_id
                WHERE t.case_id = ? ORDER BY t.lot_id, t.target_type, t.target_code
                """, (rs, n) -> new TargetRow(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getLong(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBoolean(7)), caseId);
    }

    public List<BlockRow> blockRequests(long caseId) {
        return jdbc.query("""
                SELECT b.request_id, s.site_code, b.lot_id, b.status, b.message
                FROM block_request b JOIN site s ON s.site_id = b.site_id
                WHERE b.case_id = ? ORDER BY b.request_id
                """, (rs, n) -> new BlockRow(rs.getLong(1), rs.getString(2), rs.getLong(3),
                rs.getString(4), rs.getString(5)), caseId);
    }

    public void selectLots(long caseId, List<Long> ids) {
        jdbc.update("UPDATE recall_case_lot SET selected = false WHERE case_id = ?", caseId);
        if (!ids.isEmpty()) {
            named.update("UPDATE recall_case_lot SET selected = true WHERE case_id = :caseId AND lot_id IN (:ids)",
                    new MapSqlParameterSource("caseId", caseId).addValue("ids", ids));
        }
    }

    public void refreshTargets(long caseId) {
        jdbc.update("""
                INSERT INTO recall_case_target(case_id, target_type, target_code, lot_id, status)
                SELECT ?, 'SITE', s.site_code, b.lot_id, 'OPEN'
                FROM recall_case_lot l JOIN inventory_balance b ON b.lot_id = l.lot_id AND b.qty > 0
                JOIN site s ON s.site_id = b.site_id
                WHERE l.case_id = ? AND l.selected
                  AND NOT EXISTS (SELECT 1 FROM recall_case_target t WHERE t.case_id = ?
                                  AND t.target_type = 'SITE' AND t.target_code = s.site_code AND t.lot_id = b.lot_id)
                """, caseId, caseId, caseId);
        jdbc.update("""
                UPDATE recall_case_target existing SET shipped_qty = GREATEST(0, net.shipped_qty)
                FROM (
                    SELECT t.lot_id, t.counterparty_code, -SUM(t.qty_delta) AS shipped_qty
                    FROM recall_case_lot l JOIN inventory_txn t ON t.lot_id = l.lot_id
                    JOIN customer c ON c.customer_code = t.counterparty_code
                    WHERE l.case_id = ? AND l.selected AND t.txn_type IN ('DELIVERY','RETURN')
                      AND t.counterparty_type = 'CUSTOMER'
                    GROUP BY t.lot_id, t.counterparty_code
                ) net
                WHERE existing.case_id = ? AND existing.target_type = 'CUSTOMER'
                  AND existing.lot_id = net.lot_id AND existing.target_code = net.counterparty_code
                  AND existing.shipped_qty IS DISTINCT FROM GREATEST(0, net.shipped_qty)
                """, caseId, caseId);
        jdbc.update("""
                INSERT INTO recall_case_target(case_id, target_type, target_code, lot_id, shipped_qty, status)
                SELECT ?, 'CUSTOMER', t.counterparty_code, t.lot_id, -SUM(t.qty_delta), 'OPEN'
                FROM recall_case_lot l JOIN inventory_txn t ON t.lot_id = l.lot_id
                JOIN customer c ON c.customer_code = t.counterparty_code
                WHERE l.case_id = ? AND l.selected AND t.txn_type IN ('DELIVERY','RETURN')
                  AND t.counterparty_type = 'CUSTOMER'
                GROUP BY t.lot_id, t.counterparty_code HAVING -SUM(t.qty_delta) > 0
                  AND NOT EXISTS (SELECT 1 FROM recall_case_target e WHERE e.case_id = ?
                                  AND e.target_type = 'CUSTOMER' AND e.target_code = t.counterparty_code
                                  AND e.lot_id = t.lot_id)
                """, caseId, caseId, caseId);
    }

    public void updateStatus(long caseId, String status, LocalDateTime closedAt) {
        jdbc.update("UPDATE recall_case SET status = ?, closed_at = ? WHERE case_id = ?", status, closedAt, caseId);
    }

    public void updateConfirmed(long targetId, BigDecimal qty) {
        jdbc.update("UPDATE recall_case_target SET confirmed_returned_qty = ? WHERE target_id = ?", qty, targetId);
    }

    private static CaseRow caseRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new CaseRow(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getTimestamp(4).toLocalDateTime(),
                rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toLocalDateTime());
    }

    private static LocalDate localDate(Date date) { return date == null ? null : date.toLocalDate(); }
}
