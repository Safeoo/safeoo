package com.safeoo.batch.ingest;

import java.util.List;
import java.util.Set;

import com.safeoo.dao.MasterCodeDao.ItemCode;
import com.safeoo.dao.MasterCodeDao.SiteCode;

/** 테스트용 거래 행 빌더. 기본값은 docs/samples F01 첫 줄(원재료 입고)이다. */
public final class TxnRowFixtures {

    private int lineNo = 2;
    private boolean malformed;
    private String txnId = "F01-T000000001";
    private String txnType = "MATERIAL_RECEIPT";
    private String occurredAt = "2026-12-14T08:10:00+09:00";
    private String siteCode = "F01";
    private String itemType = "MATERIAL";
    private String itemCode = "M0412";
    private String lotNo = "M0412-20261120-01";
    private String qty = "1000.000";
    private String unit = "KG";
    private String counterpartyType = "SUPPLIER";
    private String counterpartyCode = "S017";
    private String refNo = "";
    private String mfgDate = "2026-11-20";
    private String expiryDate = "2027-05-19";

    public static TxnRowFixtures aTxnRow() {
        return new TxnRowFixtures();
    }

    /** 테스트용 마스터: 사업장 F01·D01, 품목 M0412(KG)·P0123(EA), 공급사 S017, 납품처 C0042 */
    public static MasterCodes master() {
        return new MasterCodes(
                List.of(new SiteCode(1, "F01", "FACTORY"), new SiteCode(6, "D01", "DC")),
                List.of(new ItemCode(412, "M0412", "MATERIAL", "KG"), new ItemCode(123, "P0123", "PRODUCT", "EA")),
                Set.of("S017"), Set.of("C0042"));
    }

    public TxnRowFixtures malformed() { this.malformed = true; return this; }
    public TxnRowFixtures txnId(String v) { this.txnId = v; return this; }
    public TxnRowFixtures txnType(String v) { this.txnType = v; return this; }
    public TxnRowFixtures occurredAt(String v) { this.occurredAt = v; return this; }
    public TxnRowFixtures siteCode(String v) { this.siteCode = v; return this; }
    public TxnRowFixtures itemType(String v) { this.itemType = v; return this; }
    public TxnRowFixtures itemCode(String v) { this.itemCode = v; return this; }
    public TxnRowFixtures lotNo(String v) { this.lotNo = v; return this; }
    public TxnRowFixtures qty(String v) { this.qty = v; return this; }
    public TxnRowFixtures unit(String v) { this.unit = v; return this; }
    public TxnRowFixtures counterparty(String type, String code) {
        this.counterpartyType = type;
        this.counterpartyCode = code;
        return this;
    }
    public TxnRowFixtures refNo(String v) { this.refNo = v; return this; }
    public TxnRowFixtures dates(String mfg, String expiry) {
        this.mfgDate = mfg;
        this.expiryDate = expiry;
        return this;
    }

    public TxnRow build() {
        if (malformed) {
            return TxnRow.malformed(lineNo, "F01-T000000001,MATERIAL_RECEIPT");
        }
        return new TxnRow(lineNo, "raw", false, txnId, txnType, occurredAt, siteCode, itemType, itemCode, lotNo, qty,
                unit, counterpartyType, counterpartyCode, refNo, mfgDate, expiryDate);
    }
}
