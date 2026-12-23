package com.safeoo.dao.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import com.safeoo.dao.inventory.InventoryMapper.Filter;
import com.safeoo.dao.inventory.InventoryMapper.LotBalance;

/**
 * 계약: PROJECT_SPEC F03-01·F03-02·F03-03. 사업장 필터, 잔량 0 숨김, 정렬·페이지, 건수, 최신 시각.
 * 실제 PostgreSQL(Docker DB 필요). 테스트 데이터는 트랜잭션 롤백으로 지운다.
 */
@SpringBootTest
@Transactional
class InventoryMapperTest {

    private static final LocalDate BASE = LocalDate.of(2026, 12, 23);

    @Autowired InventoryMapper mapper;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        int siteA = site("TINV-A");
        int siteB = site("TINV-B");
        int item1 = item("TINV-I1");
        int item2 = item("TINV-I2");
        long i1l1 = lot("L1", item1, BASE.plusDays(10));
        long i1l2 = lot("L2", item1, BASE.plusDays(40));
        long i1l3 = lot("L3", item1, BASE.plusDays(5));
        long i2l1 = lot("L1", item2, BASE.minusDays(1));
        balance(siteA, i2l1, "5", LocalDateTime.of(2026, 12, 22, 9, 0));
        balance(siteA, i1l2, "3", LocalDateTime.of(2026, 12, 22, 10, 0));
        balance(siteA, i1l1, "0", LocalDateTime.of(2026, 12, 22, 11, 0));
        balance(siteA, i1l3, "2", LocalDateTime.of(2026, 12, 22, 8, 0));
        // 같은 LOT이 다른 사업장에도 있다. 사업장 A 결과에 섞이면 안 된다
        balance(siteB, i1l1, "7", LocalDateTime.of(2026, 12, 23, 12, 0));
    }

    @Test
    @DisplayName("사업장으로 거르면 그 사업장의 잔량만 품목 코드·LOT 번호 순으로 나오고, 잔량 0은 숨긴다")
    void findLots_bySite_onlyThatSiteSortedWithoutZero() {
        Filter filter = new Filter("TINV-A", null, null, false);

        assertThat(keys(mapper.findLots(filter, 50, 0)))
                .containsExactly("TINV-I1/L2", "TINV-I1/L3", "TINV-I2/L1");
        assertThat(mapper.countLots(filter)).isEqualTo(3);
    }

    @Test
    @DisplayName("잔량 0을 포함하라고 하면 숨긴 LOT도 정렬 위치에 나온다")
    void findLots_includeZero_showsZeroLot() {
        Filter filter = new Filter("TINV-A", null, null, true);

        assertThat(keys(mapper.findLots(filter, 50, 0)))
                .containsExactly("TINV-I1/L1", "TINV-I1/L2", "TINV-I1/L3", "TINV-I2/L1");
        assertThat(mapper.countLots(filter)).isEqualTo(4);
    }

    @Test
    @DisplayName("페이지는 정렬 순서대로 건너뛰고 잘라서 준다")
    void findLots_limitOffset_pagesInSortOrder() {
        Filter filter = new Filter("TINV-A", null, null, false);

        assertThat(keys(mapper.findLots(filter, 2, 1))).containsExactly("TINV-I1/L3", "TINV-I2/L1");
    }

    @Test
    @DisplayName("다른 사업장의 같은 LOT은 그 사업장의 잔량으로 나온다")
    void findLots_otherSite_sameLotWithItsOwnQty() {
        List<LotBalance> rows = mapper.findLots(new Filter("TINV-B", null, null, false), 50, 0);

        assertThat(keys(rows)).containsExactly("TINV-I1/L1");
        assertThat(rows.get(0).siteCode()).isEqualTo("TINV-B");
        assertThat(rows.get(0).qty()).isEqualByComparingTo("7");
    }

    @Test
    @DisplayName("없는 사업장으로 거르면 빈 결과와 0건이다")
    void findLots_unknownSite_empty() {
        Filter filter = new Filter("TINV-NONE", null, null, false);

        assertThat(mapper.findLots(filter, 50, 0)).isEmpty();
        assertThat(mapper.countLots(filter)).isZero();
        assertThat(mapper.findDataAsOf(filter)).isNull();
    }

    @Test
    @DisplayName("사업장과 품목을 함께 거르면 두 조건을 모두 만족하는 LOT만 나온다")
    void findLots_siteAndItem_bothApplied() {
        Filter filter = new Filter("TINV-A", "TINV-I2", null, false);

        assertThat(keys(mapper.findLots(filter, 50, 0))).containsExactly("TINV-I2/L1");
        assertThat(mapper.countLots(filter)).isEqualTo(1);
    }

    @Test
    @DisplayName("최신 시각은 그 사업장 잔량의 마지막 갱신 시각이다(잔량 0 포함)")
    void findDataAsOf_bySite_latestOfThatSite() {
        assertThat(mapper.findDataAsOf(new Filter("TINV-A", null, null, false)))
                .isEqualTo(LocalDateTime.of(2026, 12, 22, 11, 0));
    }

    @Test
    @DisplayName("소비기한 임박은 그 사업장에서 기준일부터 N일 안의 LOT만 소비기한 순으로 준다")
    void findByExpiry_bySite_withinDaysSortedByExpiry() {
        Filter filter = new Filter("TINV-A", null, null, false);

        // L3(+5일)·L2(+40일, 30일 밖)·L1(+10일, 잔량 0)·I2/L1(지남) 중 L3만 해당
        assertThat(keys(mapper.findByExpiry(filter, BASE, 30, false, 50, 0))).containsExactly("TINV-I1/L3");
        assertThat(mapper.countByExpiry(filter, BASE, 30, false)).isEqualTo(1);
        assertThat(keys(mapper.findByExpiry(filter, BASE, 30, true, 50, 0))).containsExactly("TINV-I2/L1");
    }

    private static List<String> keys(List<LotBalance> rows) {
        return rows.stream().map(r -> r.itemCode() + "/" + r.lotNo()).toList();
    }

    private int site(String code) {
        return jdbc.queryForObject(
                "INSERT INTO site(site_code, site_type, name) VALUES (?, 'DC', 'test') RETURNING site_id",
                Integer.class, code);
    }

    private int item(String code) {
        return jdbc.queryForObject(
                "INSERT INTO item(item_code, item_type, name, unit) VALUES (?, 'PRODUCT', 'test', 'EA') RETURNING item_id",
                Integer.class, code);
    }

    private long lot(String lotNo, int itemId, LocalDate expiry) {
        return jdbc.queryForObject(
                "INSERT INTO lot(lot_no, item_id, mfg_date, expiry_date) VALUES (?, ?, ?, ?) RETURNING lot_id",
                Long.class, lotNo, itemId, BASE.minusDays(30), expiry);
    }

    private void balance(int siteId, long lotId, String qty, LocalDateTime updatedAt) {
        jdbc.update("INSERT INTO inventory_balance(site_id, lot_id, qty, updated_at) VALUES (?, ?, ?::numeric, ?)",
                siteId, lotId, qty, updatedAt);
    }
}
