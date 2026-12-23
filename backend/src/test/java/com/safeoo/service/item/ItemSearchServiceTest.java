package com.safeoo.service.item;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.safeoo.dao.ItemDao.ItemHit;

/**
 * 실제 PostgreSQL의 품목 검색 (Docker DB 필요). 테스트 품목·공급사는 접두어 ZS로 넣고 끝나면 지운다.
 * 공급사명만으로 원재료를 나열하는 경로: 공고 제품명과 자사 품목명의 표기가 크게 달라 이름 검색이 0건이어도,
 * 공고 제조업체에게서 받는 원재료 목록을 AI가 볼 수 있게 한다(§10.4 AI-MATCH).
 */
@SpringBootTest
class ItemSearchServiceTest {

    @Autowired
    ItemSearchService service;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        cleanUp();
        jdbc.update("INSERT INTO supplier (supplier_code, name, is_virtual) VALUES "
                + "('ZS1', '주식회사 즈시험식품', TRUE), ('ZS2', '즈다른상사', TRUE)");
        jdbc.update("INSERT INTO item (item_code, item_type, name, unit, supplier_id, is_recall_linked) VALUES "
                + "('ZS-M2', 'MATERIAL', '즈시험 열대과일 디저트', 'KG', (SELECT supplier_id FROM supplier WHERE supplier_code = 'ZS1'), FALSE), "
                + "('ZS-M1', 'MATERIAL', '즈시험 콩 분말', 'KG', (SELECT supplier_id FROM supplier WHERE supplier_code = 'ZS1'), FALSE), "
                + "('ZS-M3', 'MATERIAL', '즈시험 열대과일 퓌레', 'KG', (SELECT supplier_id FROM supplier WHERE supplier_code = 'ZS2'), FALSE), "
                + "('ZS-P1', 'PRODUCT', '즈시험 열대과일 디저트 세트', 'EA', NULL, FALSE)");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM item WHERE item_code LIKE 'ZS-%'");
        jdbc.update("DELETE FROM supplier WHERE supplier_code LIKE 'ZS_'");
    }

    @Test
    @DisplayName("품목명 없이 공급사명만 주면 그 공급사의 원재료를 품목 코드 순으로 모두 돌려준다")
    void searchMaterials_supplierOnly_listsThatSuppliersMaterials() {
        assertThat(service.searchMaterials(null, "즈시험식품")).extracting(ItemHit::itemCode)
                .containsExactly("ZS-M1", "ZS-M2");
        assertThat(service.searchMaterials("  ", "즈시험식품")).extracting(ItemHit::itemCode)
                .containsExactly("ZS-M1", "ZS-M2");
    }

    @Test
    @DisplayName("공급사명만으로 찾은 결과에도 공급사 이름이 들어 있다(신뢰도 상한 판단에 쓴다)")
    void searchMaterials_supplierOnly_carriesSupplierName() {
        assertThat(service.searchMaterials(null, "즈시험식품")).extracting(ItemHit::supplierName)
                .containsOnly("주식회사 즈시험식품");
    }

    @Test
    @DisplayName("품목명과 공급사명을 함께 주면 지금처럼 둘 다 맞는 원재료만 찾는다")
    void searchMaterials_keywordAndSupplier_unchanged() {
        assertThat(service.searchMaterials("열대과일", "즈시험식품")).extracting(ItemHit::itemCode)
                .containsExactly("ZS-M2");
        assertThat(service.searchMaterials("열대과일", null)).extracting(ItemHit::itemCode)
                .contains("ZS-M2", "ZS-M3")
                .doesNotContain("ZS-P1");
    }

    @Test
    @DisplayName("품목명도 공급사명도 없으면 빈 목록이다(전체 원재료를 넘기지 않는다)")
    void searchMaterials_nothingGiven_empty() {
        assertThat(service.searchMaterials(null, null)).isEmpty();
        assertThat(service.searchMaterials(" ", "%")).isEmpty();
    }

    @Test
    @DisplayName("완제품 검색은 여전히 품목명이 있어야 한다")
    void searchProducts_requiresKeyword() {
        assertThat(service.searchProducts(null)).isEmpty();
        assertThat(service.searchProducts("열대과일 디저트 세트")).extracting(ItemHit::itemCode).contains("ZS-P1");
    }
}
