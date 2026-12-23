package com.safeoo.service.item;

import java.util.List;

import org.springframework.stereotype.Service;

import com.safeoo.dao.ItemDao;
import com.safeoo.dao.ItemDao.ItemHit;
import com.safeoo.dao.ItemDao.PurchaseRecord;

/** 품목 검색·원재료 매입 이력 (읽기 전용). AI Tool(F06-02)과 수동 검색(F06-05)이 같이 쓴다. */
@Service
public class ItemSearchService {

    static final int MAX_ITEMS = 10;
    static final int MAX_PURCHASES = 20;

    private final ItemDao itemDao;

    public ItemSearchService(ItemDao itemDao) {
        this.itemDao = itemDao;
    }

    public List<ItemHit> searchProducts(String keyword) {
        return search("PRODUCT", keyword, null);
    }

    /**
     * 원재료 검색. 품목명이 없고 공급사명만 있으면 그 공급사의 원재료를 나열한다:
     * 공고 제품명과 자사 품목명의 표기가 달라 이름 검색이 0건이어도 공고 제조업체의 원재료를 볼 수 있게 한다(§10.4).
     */
    public List<ItemHit> searchMaterials(String keyword, String supplierName) {
        String supplier = clean(supplierName);
        if (clean(keyword) == null && supplier != null) {
            return itemDao.searchItems("MATERIAL", null, supplier, MAX_ITEMS);
        }
        return search("MATERIAL", keyword, supplierName);
    }

    public List<PurchaseRecord> purchaseHistory(String itemCode) {
        if (itemCode == null || itemCode.isBlank()) {
            return List.of();
        }
        return itemDao.findPurchaseHistory(itemCode.trim(), MAX_PURCHASES);
    }

    private List<ItemHit> search(String itemType, String keyword, String supplierName) {
        String kw = clean(keyword);
        if (kw == null) {
            return List.of();
        }
        return itemDao.searchItems(itemType, kw, clean(supplierName), MAX_ITEMS);
    }

    /** LIKE 와일드카드는 지운다. 빈 값은 null */
    static String clean(String s) {
        if (s == null) {
            return null;
        }
        String v = s.replace("%", "").replace("_", "").trim();
        return v.isEmpty() ? null : v;
    }
}
