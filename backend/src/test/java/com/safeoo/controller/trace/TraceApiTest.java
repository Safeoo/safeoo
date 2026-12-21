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
        int material = jdbc.queryForObject("INSERT INTO item(item_code,item_type,name,unit) VALUES ('TTRACE-M','MATERIAL','test','KG') RETURNING item_id", Integer.class);
        int product = jdbc.queryForObject("INSERT INTO item(item_code,item_type,name,unit) VALUES ('TTRACE-P','PRODUCT','test','EA') RETURNING item_id", Integer.class);
        long m = jdbc.queryForObject("INSERT INTO lot(lot_no,item_id) VALUES ('TTRACE-M',?) RETURNING lot_id", Long.class, material);
        long p = jdbc.queryForObject("INSERT INTO lot(lot_no,item_id) VALUES ('TTRACE-P',?) RETURNING lot_id", Long.class, product);
        jdbc.update("INSERT INTO lot_genealogy VALUES (?,?,?,?,?)",p,m,"TTRACE-PROD",site,2.5);
        mvc.perform(get("/api/trace/lots/TTRACE-P?itemCode=&direction=backward").with(user("test").roles("INVENTORY_MANAGER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].relatedLotNo").value("TTRACE-M"))
                .andExpect(jsonPath("$[0].qtyUsed").value(2.5));
        mvc.perform(get("/api/trace/lots/TTRACE-M?direction=forward").with(user("test").roles("INVENTORY_MANAGER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].relatedLotNo").value("TTRACE-P"));
    }

    @Test
    void trace_invalidDirection_rejected() throws Exception {
        mvc.perform(get("/api/trace/lots/any?direction=invalid").with(user("test").roles("INVENTORY_MANAGER")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
