package com.safeoo.service.ops;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.safeoo.dao.inventory.InventoryMapper.Filter;
import com.safeoo.dao.ops.OpsDashboardMapper;
import com.safeoo.domain.auth.Role;
import com.safeoo.service.inventory.FreshnessService;
import com.safeoo.service.inventory.InventoryQueryService;

/**
 * 대시보드 카드 (F07-01, SCR-02, PROJECT_SPEC §9.1·§10.1).
 * 카드 수치는 연결된 상세 목록의 total과 같아야 한다. 재고 카드는 상세 목록과 같은 조회를 같은 초기 필터로 불러 total·dataAsOf를 그대로 쓴다.
 * 카드 건수와 기준 시각이 같은 시점을 보도록 REPEATABLE READ 한 트랜잭션에서 읽는다.
 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class OpsDashboardService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 소비기한 임박 기본 기간 (§9.1, F03-03) */
    static final int EXPIRING_DAYS = 30;
    /** 신규 공고 기본 기간: 오늘 포함 최근 7일 (§9.1) */
    static final int NEW_NOTICE_DAYS = 7;
    private static final List<String> DISCREPANCY_STATUSES = List.of("MISMATCH", "OVERDUE");

    /** 역할별 카드 (§3.2 F07 행, §9.1). 순서는 §10.1 기본 정렬: 재고 요약 → 임박 → 불일치 → 신규 공고 → 검토 대기 */
    private static final Map<Role, Set<CardKey>> CARDS_BY_ROLE = Map.of(
            Role.INVENTORY_MANAGER, Set.of(CardKey.INVENTORY_SUMMARY, CardKey.EXPIRING, CardKey.TRANSFER_DISCREPANCY),
            Role.QUALITY_MANAGER, Set.of(CardKey.INVENTORY_SUMMARY, CardKey.NEW_NOTICES, CardKey.PENDING_REVIEW),
            Role.ADMIN, Set.of(CardKey.values()));

    private final InventoryQueryService inventory;
    private final FreshnessService freshness;
    private final OpsDashboardMapper mapper;
    private final Clock clock;

    public OpsDashboardService(InventoryQueryService inventory, FreshnessService freshness,
                               OpsDashboardMapper mapper, Clock clock) {
        this.inventory = inventory;
        this.freshness = freshness;
        this.mapper = mapper;
        this.clock = clock;
    }

    public Dashboard dashboard(Role role) {
        Set<CardKey> allowed = role == null ? Set.of() : CARDS_BY_ROLE.getOrDefault(role, Set.of());
        FreshnessAlert alert = freshnessAlert();
        List<Card> cards = new ArrayList<>();
        for (CardKey key : CardKey.values()) {
            if (allowed.contains(key)) {
                cards.add(card(key, alert.warning()));
            }
        }
        return new Dashboard(cards, alert);
    }

    private Card card(CardKey key, boolean feedWarning) {
        return switch (key) {
            case INVENTORY_SUMMARY -> inventorySummary(feedWarning);
            case EXPIRING -> expiring(feedWarning);
            case TRANSFER_DISCREPANCY -> transferDiscrepancy(feedWarning);
            case NEW_NOTICES -> newNotices();
            case PENDING_REVIEW -> pendingReview();
        };
    }

    /** 재고 요약: SCR-03 기본 화면(사업장별 집계, 잔량 0 제외)의 행 수 */
    private Card inventorySummary(boolean feedWarning) {
        var page = inventory.summary(new Filter(null, null, null, false), true, 0, 1);
        return new Card(CardKey.INVENTORY_SUMMARY, page.total(), null, page.dataAsOf(), feedWarning,
                filter("groupBy", "site"));
    }

    /** 소비기한 임박: 오늘(KST)부터 30일까지의 LOT 행. 만료 LOT은 따로 세고 임박 건수에서 뺀다 */
    private Card expiring(boolean feedWarning) {
        LocalDate today = LocalDate.now(clock.withZone(KST));
        var expiring = inventory.byExpiry(null, today, EXPIRING_DAYS, false, 0, 1);
        var expired = inventory.byExpiry(null, today, EXPIRING_DAYS, true, 0, 1);
        return new Card(CardKey.EXPIRING, expiring.total(), expired.total(), expiring.dataAsOf(), feedWarning,
                filter("baseDate", today.toString(), "days", String.valueOf(EXPIRING_DAYS)));
    }

    /** 이동 불일치: MISMATCH 또는 OVERDUE인 이동 건 (SCR-05 불일치 탭 기본 조건) */
    private Card transferDiscrepancy(boolean feedWarning) {
        var page = inventory.transfers(null, DISCREPANCY_STATUSES, 0, 1);
        return new Card(CardKey.TRANSFER_DISCREPANCY, page.total(), null, page.dataAsOf(), feedWarning,
                filter("tab", "discrepancies"));
    }

    /** 신규 공고: 최초 수집 시각이 6일 전 00:00(KST)부터 지금까지. 클릭 때 계산한 시작·종료 시각을 그대로 넘긴다 */
    private Card newNotices() {
        LocalDateTime now = LocalDateTime.now(clock.withZone(KST));
        LocalDateTime from = now.toLocalDate().minusDays(NEW_NOTICE_DAYS - 1L).atStartOfDay();
        long count = mapper.countNewNotices(from, now);
        return new Card(CardKey.NEW_NOTICES, count, null, kst(mapper.findNoticeDataAsOf()), false,
                filter("firstSeenFrom", kst(from).toString(), "firstSeenTo", kst(now).toString()));
    }

    /** 검토 대기: PENDING 후보가 있는 공고 수 */
    private Card pendingReview() {
        return new Card(CardKey.PENDING_REVIEW, mapper.countPendingReviewNotices(), null,
                kst(mapper.findPendingReviewDataAsOf()), false, filter("candidateStatus", "PENDING"));
    }

    /** 사업장 수신 상태(F03-06). 하나라도 미수신·지연·순번 누락이면 재고 카드에 경고를 붙인다 */
    private FreshnessAlert freshnessAlert() {
        var sites = freshness.read();
        int stale = 0;
        int noData = 0;
        int missingSeq = 0;
        for (var site : sites.content()) {
            if ("STALE".equals(site.status())) {
                stale++;
            } else if ("NO_DATA".equals(site.status())) {
                noData++;
            }
            if (site.missingSeq() != null && !site.missingSeq().isBlank()) {
                missingSeq++;
            }
        }
        return new FreshnessAlert(stale, noData, missingSeq, stale + noData + missingSeq > 0, sites.dataAsOf());
    }

    private static Map<String, String> filter(String... keyValues) {
        Map<String, String> filter = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            filter.put(keyValues[i], keyValues[i + 1]);
        }
        return filter;
    }

    private static OffsetDateTime kst(LocalDateTime time) {
        return time == null ? null : time.atZone(KST).toOffsetDateTime();
    }

    public enum CardKey { INVENTORY_SUMMARY, EXPIRING, TRANSFER_DISCREPANCY, NEW_NOTICES, PENDING_REVIEW }

    public record Dashboard(List<Card> cards, FreshnessAlert freshness) {}

    /**
     * @param count 연결된 목록의 total과 같은 건수
     * @param expiredCount 임박 카드만: 이미 만료된 LOT 행 수(임박 건수와 별도)
     * @param feedWarning 원천 사업장 중 미수신·지연·순번 누락이 있으면 true (재고 카드만)
     * @param filter 연결 목록의 쿼리 파라미터 그대로 (§10.1)
     */
    public record Card(CardKey key, long count, Long expiredCount, OffsetDateTime dataAsOf, boolean feedWarning,
                       Map<String, String> filter) {}

    /** @param warning 미수신·지연·순번 누락 사업장이 하나라도 있으면 true */
    public record FreshnessAlert(int staleSites, int noDataSites, int missingSeqSites, boolean warning,
                                 OffsetDateTime dataAsOf) {}
}
