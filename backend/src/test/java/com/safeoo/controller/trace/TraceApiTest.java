package com.safeoo.controller.trace;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TraceApiTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void trace_emptyOptionalItemCode_returnsGenealogy() throws Exception {
        int site = jdbc.queryForObject("INSERT INTO site(site_code,site_type,name) VALUES ('TTRACE','FACTORY','test') RETURNING site_id", Integer.class);
        int supplier = jdbc.queryForObject("INSERT INTO supplier(supplier_code,name) VALUES ('TTRACE-S','test') RETURNING supplier_id", Integer.class);
        int material = jdbc.queryForObject("INSERT INTO item(item_code,item_type,name,unit,supplier_id) VALUES ('TTRACE-M','MATERIAL','test','KG',?) RETURNING item_id", Integer.class, supplier);
        int product = jdbc.queryForObject("INSERT INTO item(item_code,item_type,name,unit) VALUES ('TTRACE-P','PRODUCT','test','EA') RETURNING item_id", Integer.class);
        int product2 = jdbc.queryForObject("INSERT INTO item(item_code,item_type,name,unit) VALUES ('TTRACE-P2','PRODUCT','test','EA') RETURNING item_id", Integer.class);
        long m = jdbc.queryForObject("INSERT INTO lot(lot_no,item_id) VALUES ('TTRACE-M',?) RETURNING lot_id", Long.class, material);
        long p = jdbc.queryForObject("INSERT INTO lot(lot_no,item_id) VALUES ('TTRACE-P',?) RETURNING lot_id", Long.class, product);
        long p2 = jdbc.queryForObject("INSERT INTO lot(lot_no,item_id) VALUES ('TTRACE-P2',?) RETURNING lot_id", Long.class, product2);
        jdbc.update("INSERT INTO lot_genealogy VALUES (?,?,?,?,?)",p,m,"TTRACE-PROD",site,2.5);
        jdbc.update("INSERT INTO lot_genealogy VALUES (?,?,?,?,?)",p2,m,"TTRACE-PROD",site,1.5);
        int dc = jdbc.queryForObject("INSERT INTO site(site_code,site_type,name) VALUES ('TTRACE-DC','DC','test') RETURNING site_id", Integer.class);
        jdbc.update("INSERT INTO transfer(shipment_no,from_site_id,to_site_id,lot_id,qty_out,qty_in,status) VALUES ('TTRACE-S',?,?,?,10,10,'RECEIVED')",site,dc,p);
        jdbc.update("INSERT INTO transfer(shipment_no,from_site_id,to_site_id,lot_id,qty_out,qty_in,status) VALUES ('TTRACE-S2',?,?,?,3,3,'RECEIVED')",site,dc,p2);
        for (int n=0;n<3;n++) {
            jdbc.update("INSERT INTO inventory_txn(site_id,source_txn_id,txn_type,lot_id,qty_delta,counterparty_type,counterparty_code,occurred_at,file_id,content_hash,ingested_at) VALUES (?,?,?,?,?,'CUSTOMER','TTRACE-C',TIMESTAMP '2026-12-21 10:00',1,repeat('a',64),TIMESTAMP '2026-12-21 10:00')",dc,"TTRACE-"+n,n==2?"RETURN":"DELIVERY",p,n==2?2:-5);
        }
        jdbc.update("INSERT INTO inventory_txn(site_id,source_txn_id,txn_type,lot_id,qty_delta,counterparty_type,counterparty_code,occurred_at,file_id,content_hash,ingested_at) VALUES (?,'TTRACE-P2-D','DELIVERY',?,-3,'CUSTOMER','TTRACE-C2',TIMESTAMP '2026-12-21 10:00',1,repeat('a',64),TIMESTAMP '2026-12-21 10:00')",dc,p2);
        mvc.perform(get("/api/trace/lots/TTRACE-P?itemCode=&direction=backward").with(user("test").roles("INVENTORY_MANAGER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].relatedLotNo").value("TTRACE-M"))
                .andExpect(jsonPath("$[0].supplierCode").value("TTRACE-S"))
                .andExpect(jsonPath("$[0].qtyUsed").value(2.5));
        mvc.perform(get("/api/trace/lots/TTRACE-M?direction=forward").with(user("test").roles("INVENTORY_MANAGER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].relatedLotNo").value("TTRACE-P"))
                .andExpect(jsonPath("$[0].supplierCode").value("TTRACE-S"))
                .andExpect(jsonPath("$[0].movements[0].fromSite").value("TTRACE"))
                .andExpect(jsonPath("$[0].movements[0].toSite").value("TTRACE-DC"))
                .andExpect(jsonPath("$[0].movements[0].qtyIn").value(10))
                .andExpect(jsonPath("$[0].netDeliveries[0].customerCode").value("TTRACE-C"))
                .andExpect(jsonPath("$[0].netDeliveries[0].netQty").value(8))
                .andExpect(jsonPath("$[1].relatedLotNo").value("TTRACE-P2"))
                .andExpect(jsonPath("$[1].movements[0].shipmentNo").value("TTRACE-S2"))
                .andExpect(jsonPath("$[1].netDeliveries[0].customerCode").value("TTRACE-C2"))
                .andExpect(jsonPath("$[1].netDeliveries[0].netQty").value(3));
    }

    @Test
    void trace_invalidDirection_rejected() throws Exception {
        mvc.perform(get("/api/trace/lots/any?direction=invalid").with(user("test").roles("INVENTORY_MANAGER")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
