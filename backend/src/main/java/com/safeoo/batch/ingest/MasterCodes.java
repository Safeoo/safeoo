package com.safeoo.batch.ingest;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import com.safeoo.dao.MasterCodeDao;
import com.safeoo.dao.MasterCodeDao.ItemCode;
import com.safeoo.dao.MasterCodeDao.SiteCode;

/** 검증용 마스터 코드 스냅샷. 한 파일(Step) 동안 바뀌지 않는다고 본다. */
public final class MasterCodes {

    private final Map<String, SiteCode> sites;
    private final Map<String, ItemCode> items;
    private final Set<String> suppliers;
    private final Set<String> customers;

    public MasterCodes(Iterable<SiteCode> sites, Iterable<ItemCode> items, Set<String> suppliers, Set<String> customers) {
        this.sites = toMap(sites, SiteCode::siteCode);
        this.items = toMap(items, ItemCode::itemCode);
        this.suppliers = Set.copyOf(suppliers);
        this.customers = Set.copyOf(customers);
    }

    public static MasterCodes load(MasterCodeDao dao) {
        return new MasterCodes(dao.findSites(), dao.findItems(),
                Set.copyOf(dao.findSupplierCodes()), Set.copyOf(dao.findCustomerCodes()));
    }

    public Optional<SiteCode> site(String code) {
        return Optional.ofNullable(sites.get(code));
    }

    public Optional<ItemCode> item(String code) {
        return Optional.ofNullable(items.get(code));
    }

    /** 거래 상대 코드가 그 유형(SITE/CUSTOMER/SUPPLIER)의 마스터에 있는가. 모르는 유형이면 false */
    public boolean knowsCounterparty(String type, String code) {
        return switch (type) {
            case "SITE" -> sites.containsKey(code);
            case "CUSTOMER" -> customers.contains(code);
            case "SUPPLIER" -> suppliers.contains(code);
            default -> false;
        };
    }

    private static <T> Map<String, T> toMap(Iterable<T> values, Function<T, String> key) {
        return StreamSupport.stream(values.spliterator(), false)
                .collect(Collectors.toUnmodifiableMap(key, Function.identity()));
    }
}
