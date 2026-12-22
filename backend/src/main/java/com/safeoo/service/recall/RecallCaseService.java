package com.safeoo.service.recall;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.safeoo.dao.RecallCaseDao;
import com.safeoo.dao.RecallCaseDao.CandidateLot;
import com.safeoo.dao.RecallCaseDao.BlockRow;
import com.safeoo.dao.RecallCaseDao.CaseRow;
import com.safeoo.dao.RecallCaseDao.LotRow;
import com.safeoo.dao.RecallCaseDao.StockRow;
import com.safeoo.dao.RecallCaseDao.TargetRow;
import com.safeoo.domain.notice.DateRange;
import com.safeoo.domain.notice.RecallNotice;
import com.safeoo.domain.recall.RecallCaseStatus;
import com.safeoo.service.notice.i0490.I0490NoticeMapper;

@Service
public class RecallCaseService {
    private final RecallCaseDao dao;
    private final Clock clock;

    public RecallCaseService(RecallCaseDao dao, Clock clock) {
        this.dao = dao;
        this.clock = clock;
    }

    public record CaseId(long caseId) {}
    public record Detail(long caseId, long noticeId, String status, LocalDateTime createdAt,
                         LocalDateTime closedAt, List<LotRow> lots, List<StockRow> stock,
                         List<TargetRow> targets, List<BlockRow> blockRequests) {}
    public record Page<T>(List<T> content, int page, int size, long total, LocalDateTime dataAsOf) {}

    @Transactional
    public CaseId register(long noticeId, List<Long> candidateIds, int userId) {
        if (candidateIds == null || candidateIds.isEmpty() || candidateIds.stream().anyMatch(id -> id == null || id < 1)
                || new HashSet<>(candidateIds).size() != candidateIds.size()) {
            throw Problem.validation("candidateIds", "후보 ID를 중복 없이 하나 이상 입력하세요.");
        }
        var notice = dao.lockNotice(noticeId);
        if (notice == null) throw Problem.notFound("공고를 찾을 수 없습니다.");
        if (dao.existsForNotice(noticeId)) throw Problem.invalidState("이미 등록된 회수 건입니다.");
        var candidates = dao.candidates(noticeId, candidateIds);
        if (candidates.size() != candidateIds.size()
                || candidates.stream().anyMatch(c -> !"ACCEPTED".equals(c.status()))) {
            throw Problem.invalidState("채택된 후보만 회수 건에 사용할 수 있습니다.");
        }

        RecallNotice parsed = notice.rawJson() == null ? null : I0490NoticeMapper.fromRawJson(notice.rawJson());
        DateRange mfg = parsed == null ? null : parsed.mfgDateRange();
        DateRange expiry = parsed == null ? null : parsed.expiryDateRange();
        long caseId = dao.insertCase(noticeId, userId, LocalDateTime.now(clock));
        Set<Long> seen = new HashSet<>();
        for (var candidate : candidates) {
            for (CandidateLot lot : dao.lotsForCandidate(candidate)) {
                if (seen.add(lot.lotId())) {
                    dao.insertLot(caseId, lot, matches(lot.mfgDate(), mfg) && matches(lot.expiryDate(), expiry)
                            && (mfg != null || expiry != null));
                }
            }
        }
        dao.refreshTargets(caseId);
        return new CaseId(caseId);
    }

    @Transactional(readOnly = true)
    public Page<CaseRow> list(int page, int size) {
        var rows = dao.listCases(size, (long) page * size);
        return new Page<>(rows, page, size, dao.countCases(), dao.latestCaseAt());
    }

    @Transactional(readOnly = true)
    public Detail detail(long caseId) {
        CaseRow row = dao.findCase(caseId);
        if (row == null) throw Problem.notFound("회수 건을 찾을 수 없습니다.");
        return detail(row);
    }

    @Transactional
    public Detail selectLots(long caseId, List<Long> lotIds) {
        CaseRow row = requiredLocked(caseId);
        ensureEditable(row);
        if (lotIds == null || lotIds.stream().anyMatch(id -> id == null || id < 1)
                || new HashSet<>(lotIds).size() != lotIds.size()) {
            throw Problem.validation("lotIds", "LOT ID를 중복 없이 입력하세요.");
        }
        Set<Long> available = dao.lots(caseId).stream().map(LotRow::lotId).collect(java.util.stream.Collectors.toSet());
        if (!available.containsAll(lotIds)) throw Problem.validation("lotIds", "이 회수 건의 후보 LOT만 선택할 수 있습니다.");
        dao.selectLots(caseId, lotIds);
        dao.refreshTargets(caseId);
        return detail(row);
    }

    @Transactional
    public Detail refreshTargets(long caseId) {
        CaseRow row = requiredLocked(caseId);
        ensureEditable(row);
        dao.refreshTargets(caseId);
        return detail(row);
    }

    @Transactional
    public Detail changeStatus(long caseId, RecallCaseStatus next) {
        CaseRow row = requiredLocked(caseId);
        if (next == null) throw Problem.validation("status", "상태를 입력하세요.");
        try {
            RecallCaseStatus.valueOf(row.status()).transitTo(next);
        } catch (IllegalStateException e) {
            throw Problem.invalidState(e.getMessage());
        }
        if (next == RecallCaseStatus.IN_PROGRESS && dao.lots(caseId).stream().noneMatch(LotRow::selected)) {
            throw Problem.invalidState("진행할 대상 LOT을 먼저 확정하세요.");
        }
        dao.updateStatus(caseId, next.name(), next == RecallCaseStatus.COMPLETED || next == RecallCaseStatus.CANCELLED
                ? LocalDateTime.now(clock) : null);
        return detail(caseId);
    }

    @Transactional
    public Detail confirmReturned(long caseId, long targetId, BigDecimal qty) {
        CaseRow row = requiredLocked(caseId);
        ensureEditable(row);
        if (!"IN_PROGRESS".equals(row.status())) {
            throw Problem.invalidState("진행 중인 회수 건에서만 확인 회수량을 입력할 수 있습니다.");
        }
        TargetRow target = dao.targets(caseId).stream().filter(t -> t.targetId() == targetId).findFirst()
                .orElseThrow(() -> Problem.notFound("회수 대상을 찾을 수 없습니다."));
        if (!"CUSTOMER".equals(target.targetType()) || !target.selected()) {
            throw Problem.validation("targetId", "선택된 LOT의 납품처 대상만 확인 수량을 입력할 수 있습니다.");
        }
        if (qty == null || qty.scale() > 3 || qty.signum() < 0 || qty.compareTo(target.shippedQty()) > 0) {
            throw Problem.validation("confirmedReturnedQty", "0 이상이며 순납품량 이하인 수량을 입력하세요.");
        }
        dao.updateConfirmed(targetId, qty);
        return detail(row);
    }

    private CaseRow requiredLocked(long caseId) {
        CaseRow row = dao.lockCase(caseId);
        if (row == null) throw Problem.notFound("회수 건을 찾을 수 없습니다.");
        return row;
    }

    private static void ensureEditable(CaseRow row) {
        if ("COMPLETED".equals(row.status()) || "CANCELLED".equals(row.status())) {
            throw Problem.invalidState("종료된 회수 건은 변경할 수 없습니다.");
        }
    }

    private Detail detail(CaseRow row) {
        return new Detail(row.caseId(), row.noticeId(), row.status(), row.createdAt(), row.closedAt(),
                dao.lots(row.caseId()), dao.stock(row.caseId()), dao.targets(row.caseId()),
                dao.blockRequests(row.caseId()));
    }

    private static boolean matches(java.time.LocalDate value, DateRange range) {
        return range == null || value != null && !value.isBefore(range.start()) && !value.isAfter(range.end());
    }

    public static class Problem extends RuntimeException {
        private final String code;
        private final String field;

        private Problem(String code, String field, String message) {
            super(message);
            this.code = code;
            this.field = field;
        }

        public String code() { return code; }
        public String field() { return field; }
        public static Problem validation(String field, String message) { return new Problem("VALIDATION_FAILED", field, message); }
        public static Problem notFound(String message) { return new Problem("NOT_FOUND", null, message); }
        public static Problem invalidState(String message) { return new Problem("INVALID_STATE", null, message); }
    }
}
