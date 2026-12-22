package com.safeoo.service.recall;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.safeoo.config.IngestProperties;
import com.safeoo.dao.RecallCaseDao;
import com.safeoo.service.recall.RecallCaseService.Problem;

/** outbox 요청 파일과 Simulator ACK 파일의 상태 전이(F05-06). */
@Service
public class BlockRequestService {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final RecallCaseDao cases;
    private final IngestProperties properties;
    private final Clock clock;

    public BlockRequestService(JdbcTemplate jdbc, RecallCaseDao cases, IngestProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.cases = cases;
        this.properties = properties;
        this.clock = clock;
    }

    private record Request(long id, long caseId, String siteCode, long lotId, String lotNo,
                           String itemCode, String status, LocalDateTime sentAt) {}

    @Transactional
    public void request(long caseId, List<String> siteCodes) {
        var recall = cases.lockCase(caseId);
        if (recall == null) throw Problem.notFound("회수 건을 찾을 수 없습니다.");
        if (!"IN_PROGRESS".equals(recall.status())) throw Problem.invalidState("진행 중인 회수 건에서만 차단을 요청할 수 있습니다.");
        if (siteCodes == null || siteCodes.isEmpty() || siteCodes.stream().anyMatch(s -> s == null || !s.matches("[A-Za-z0-9-]{1,10}"))
                || new HashSet<>(siteCodes).size() != siteCodes.size()) {
            throw Problem.validation("siteCodes", "사업장 코드를 중복 없이 입력하세요.");
        }
        var rows = named.query("""
                SELECT DISTINCT s.site_id, s.site_code, l.lot_id
                FROM recall_case_lot c JOIN inventory_balance b ON b.lot_id = c.lot_id AND b.qty > 0
                JOIN site s ON s.site_id = b.site_id JOIN lot l ON l.lot_id = c.lot_id
                WHERE c.case_id = :caseId AND c.selected AND s.site_code IN (:sites)
                ORDER BY s.site_id, l.lot_id
                """, new MapSqlParameterSource("caseId", caseId).addValue("sites", siteCodes),
                (rs, n) -> new Object[]{rs.getInt(1), rs.getString(2), rs.getLong(3)});
        if (rows.isEmpty() || rows.stream().map(r -> (String) r[1]).distinct().count() != siteCodes.size()) {
            throw Problem.validation("siteCodes", "선택된 LOT의 재고가 있는 사업장만 요청할 수 있습니다.");
        }
        for (Object[] row : rows) {
            int siteId = (int) row[0];
            long lotId = (long) row[2];
            var existing = jdbc.query("""
                    SELECT request_id, status FROM block_request
                    WHERE case_id = ? AND site_id = ? AND lot_id = ? ORDER BY request_id DESC LIMIT 1
                    """, (rs, n) -> new Object[]{rs.getLong(1), rs.getString(2)}, caseId, siteId, lotId);
            if (existing.isEmpty()) {
                jdbc.update("""
                        INSERT INTO block_request(case_id,site_id,lot_id,status,requested_at)
                        VALUES (?,?,?,'REQUESTED',?)
                        """, caseId, siteId, lotId, LocalDateTime.now(clock));
            } else if ("FAILED".equals(existing.get(0)[1])) {
                jdbc.update("""
                        UPDATE block_request SET status='REQUESTED', requested_at=?, sent_at=NULL,
                            acked_at=NULL, message=NULL WHERE request_id=?
                        """, LocalDateTime.now(clock), existing.get(0)[0]);
            }
        }
    }

    @Scheduled(fixedDelayString = "${safeoo.block.poll-ms:5000}")
    public void poll() {
        for (Request request : pending("REQUESTED")) send(request);
        for (Request request : pending("SENT")) receive(request);
    }

    private List<Request> pending(String status) {
        return jdbc.query("""
                SELECT b.request_id, b.case_id, s.site_code, b.lot_id, l.lot_no, i.item_code,
                       b.status, b.sent_at
                FROM block_request b JOIN site s ON s.site_id = b.site_id
                JOIN lot l ON l.lot_id = b.lot_id JOIN item i ON i.item_id = l.item_id
                WHERE b.status = ? ORDER BY b.request_id
                """, (rs, n) -> new Request(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4),
                rs.getString(5), rs.getString(6), rs.getString(7),
                rs.getTimestamp(8) == null ? null : rs.getTimestamp(8).toLocalDateTime()), status);
    }

    private void send(Request request) {
        Path dir = Path.of(properties.dataDir(), "outbox", request.siteCode());
        Path target = dir.resolve("BLOCK_" + request.id() + ".csv");
        try {
            Files.createDirectories(dir);
            Path temp = Files.createTempFile(dir, "BLOCK_" + request.id(), ".tmp");
            try {
                String csv = "request_id,lot_no,item_code,reason,requested_at\n"
                        + request.id() + "," + request.lotNo() + "," + request.itemCode() + ","
                        + "회수 건 " + request.caseId() + "," + LocalDateTime.now(clock) + "\n";
                Files.writeString(temp, csv, StandardCharsets.UTF_8);
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(temp); }
            jdbc.update("UPDATE block_request SET status='SENT', sent_at=?, message=NULL WHERE request_id=? AND status='REQUESTED'",
                    LocalDateTime.now(clock), request.id());
        } catch (IOException e) {
            jdbc.update("UPDATE block_request SET status='FAILED', message=? WHERE request_id=? AND status='REQUESTED'",
                    "요청 파일 생성 실패: " + e.getClass().getSimpleName(), request.id());
        }
    }

    private void receive(Request request) {
        Path ack = Path.of(properties.dataDir(), "inbox", request.siteCode(), "ack", "ACK_" + request.id() + ".csv");
        if (!Files.exists(ack)) {
            if (request.sentAt() != null && Duration.between(request.sentAt(), LocalDateTime.now(clock)).toMinutes() >= 5) {
                jdbc.update("UPDATE block_request SET status='FAILED', message='ACK 시간 초과' WHERE request_id=? AND status='SENT'", request.id());
            }
            return;
        }
        try {
            var lines = Files.readAllLines(ack, StandardCharsets.UTF_8);
            if (lines.size() != 2 || !"request_id,result,applied_at,message".equals(lines.get(0))) {
                throw new IllegalArgumentException("ACK 형식 오류");
            }
            String[] fields = lines.get(1).split(",", 4);
            if (fields.length < 3 || !Long.toString(request.id()).equals(fields[0])) {
                throw new IllegalArgumentException("ACK 요청 ID 불일치");
            }
            String status = "OK".equals(fields[1]) ? "ACKED" : "FAILED";
            if (!"OK".equals(fields[1]) && !"FAIL".equals(fields[1])) throw new IllegalArgumentException("ACK 결과 오류");
            LocalDateTime appliedAt = LocalDateTime.parse(fields[2]);
            jdbc.update("""
                    UPDATE block_request SET status=?, acked_at=?, message=?
                    WHERE request_id=? AND status='SENT'
                    """, status, appliedAt, fields.length == 4 ? fields[3] : null, request.id());
        } catch (IOException | IllegalArgumentException e) {
            jdbc.update("UPDATE block_request SET status='FAILED', message=? WHERE request_id=? AND status='SENT'",
                    "ACK 처리 실패: " + e.getMessage(), request.id());
        } finally {
            try { Files.deleteIfExists(ack); } catch (IOException ignored) { /* 다음 정리 주기에 처리 */ }
        }
    }
}
