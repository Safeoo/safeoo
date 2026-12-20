package com.safeoo.dao;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;

/** 적재 검증용 마스터 코드 (사업장·품목·공급사·납품처). 규모가 작아(⑦: 품목 1,000) Step마다 한 번에 읽는다. */
@Mapper
public interface MasterCodeDao {

    record SiteCode(int siteId, String siteCode, String siteType) {
    }

    record ItemCode(int itemId, String itemCode, String itemType, String unit) {
    }

    List<SiteCode> findSites();

    List<ItemCode> findItems();

    List<String> findSupplierCodes();

    List<String> findCustomerCodes();
}
