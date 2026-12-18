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

    public List<ItemHit> searchMaterials(String keyword, String supplierName) {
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
