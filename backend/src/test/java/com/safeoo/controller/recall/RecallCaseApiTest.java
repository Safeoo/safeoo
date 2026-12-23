package com.safeoo.controller.recall;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import com.safeoo.domain.auth.Role;
import com.safeoo.service.auth.LoginUser;
import com.safeoo.service.recall.BlockRequestService;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RecallCaseApiTest {
    private static final Path DATA_DIR = temporaryDataDir();
    @DynamicPropertySource
    static void dataDir(DynamicPropertyRegistry registry) {
        registry.add("safeoo.ingest.data-dir", DATA_DIR::toString);
        registry.add("safeoo.block.poll-ms", () -> "3600000");
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired BlockRequestService blocks;

    long noticeId;
    long candidateId;
    long selectedLotId;
    long otherLotId;
    int qaId;

    @BeforeEach
    void setUp() {
        qaId = jdbc.queryForObject("""
                INSERT INTO app_user(username,password_hash,role,name)
                VALUES ('f05-qa','x','QUALITY_MANAGER','test') RETURNING user_id
                """, Integer.class);
        int site = jdbc.queryForObject("""
                INSERT INTO site(site_code,site_type,name) VALUES ('F05-S','FACTORY','test') RETURNING site_id
                """, Integer.class);
        int item = jdbc.queryForObject("""
                INSERT INTO item(item_code,item_type,name,unit) VALUES ('F05-P','PRODUCT','test','EA') RETURNING item_id
                """, Integer.class);
        selectedLotId = jdbc.queryForObject("""
                INSERT INTO lot(item_id,lot_no,mfg_date) VALUES (?,'F05-P-1',DATE '2026-12-14') RETURNING lot_id
                """, Long.class, item);
        otherLotId = jdbc.queryForObject("""
                INSERT INTO lot(item_id,lot_no,mfg_date) VALUES (?,'F05-P-2',DATE '2026-12-15') RETURNING lot_id
                """, Long.class, item);
        jdbc.update("INSERT INTO inventory_balance(site_id,lot_id,qty) VALUES (?,?,5)", site, selectedLotId);
        jdbc.update("INSERT INTO customer(customer_code,name) VALUES ('F05-C','test')");
        jdbc.update("""
                INSERT INTO inventory_txn(site_id,source_txn_id,txn_type,lot_id,qty_delta,
                    counterparty_type,counterparty_code,occurred_at,file_id,content_hash,ingested_at)
                VALUES (?,'F05-D','DELIVERY',?,-10,'CUSTOMER','F05-C',TIMESTAMP '2026-12-14 10:00',1,repeat('a',64),TIMESTAMP '2026-12-14 10:00')
                """, site, selectedLotId);
        noticeId = jdbc.queryForObject("""
                INSERT INTO recall_notice(rtrvldsuse_seq,raw_json)
                VALUES ('F05-N', '{"RTRVLDSUSE_SEQ":"F05-N","MNFDT":"2026-12-14"}'::jsonb)
                RETURNING notice_id
                """, Long.class);
        candidateId = jdbc.queryForObject("""
                INSERT INTO match_candidate(notice_id,item_id,status) VALUES (?,?,'ACCEPTED') RETURNING candidate_id
                """, Long.class, noticeId, item);
    }

    @Test
    void register_selectsDateMatchedLot_andCalculatesTargets() throws Exception {
        long caseId = register();
        mvc.perform(get("/api/recalls/{id}", caseId).with(user(qa())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lots[0].lotId").value(selectedLotId))
                .andExpect(jsonPath("$.lots[0].selected").value(true))
                .andExpect(jsonPath("$.lots[1].selected").value(false))
                .andExpect(jsonPath("$.stock[0].qty").value(5))
                .andExpect(jsonPath("$.targets[0].shippedQty").value(10));
        mvc.perform(get("/api/recalls").with(user(qa())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void registration_requiresAcceptedCandidate_andQualityRole() throws Exception {
        jdbc.update("UPDATE match_candidate SET status='PENDING' WHERE candidate_id=?", candidateId);
        mvc.perform(post("/api/recalls").with(user(qa())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        mvc.perform(post("/api/recalls").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isForbidden());
    }

    @Test
    void confirmLots_statusAndReturnedQuantity_obeyTransitions() throws Exception {
        long caseId = register();
        mvc.perform(put("/api/recalls/{id}/lots", caseId).with(user(qa())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"lotIds\":[" + selectedLotId + "," + otherLotId + "]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lots[1].selected").value(true));
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isConflict());
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk());
        long targetId = jdbc.queryForObject("""
                SELECT target_id FROM recall_case_target WHERE case_id=? AND target_type='CUSTOMER'
                """, Long.class, caseId);
        mvc.perform(patch("/api/recalls/{id}/targets/{targetId}", caseId, targetId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmedReturnedQty\":11}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/recalls/{id}/targets/{targetId}", caseId, targetId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmedReturnedQty\":3}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.targets[0].confirmedReturnedQty").value(3));
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void blockRequest_writesOutboxAndConsumesAck() throws Exception {
        long caseId = register();
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/recalls/{id}/block-requests", caseId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"siteCodes\":[\"F05-S\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.blockRequests[0].status").value("REQUESTED"));

        long requestId = jdbc.queryForObject("SELECT request_id FROM block_request WHERE case_id=?", Long.class, caseId);
        blocks.poll();
        Path outbox = DATA_DIR.resolve("outbox/F05-S/BLOCK_" + requestId + ".csv");
        org.assertj.core.api.Assertions.assertThat(outbox).exists();
        org.assertj.core.api.Assertions.assertThat(Files.readString(outbox)).contains("F05-P-1");
        Path ack = DATA_DIR.resolve("inbox/F05-S/ack/ACK_" + requestId + ".csv");
        Files.createDirectories(ack.getParent());
        Files.writeString(ack, "request_id,result,applied_at,message\n" + requestId + ",OK,2026-12-22T10:00:00,적용\n");
        blocks.poll();
        mvc.perform(get("/api/recalls/{id}", caseId).with(user(qa())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.blockRequests[0].status").value("ACKED"));
        org.assertj.core.api.Assertions.assertThat(Files.exists(ack)).isFalse();
    }

    @Test
    void materialCandidate_andUnparsedDate_requireManualLotSelection() throws Exception {
        int material = jdbc.queryForObject("""
                INSERT INTO item(item_code,item_type,name,unit) VALUES ('F05-M','MATERIAL','test','KG') RETURNING item_id
                """, Integer.class);
        long materialLot = jdbc.queryForObject("""
                INSERT INTO lot(item_id,lot_no) VALUES (?,'F05-M-1') RETURNING lot_id
                """, Long.class, material);
        int site = jdbc.queryForObject("SELECT site_id FROM site WHERE site_code='F05-S'", Integer.class);
        jdbc.update("INSERT INTO lot_genealogy(product_lot_id,material_lot_id,production_no,site_id,qty_used) VALUES (?,?, 'F05-PROD', ?, 2)",
                selectedLotId, materialLot, site);
        jdbc.update("UPDATE recall_notice SET raw_json = '{\"RTRVLDSUSE_SEQ\":\"F05-N\",\"MNFDT\":\"데이터없음\"}'::jsonb WHERE notice_id=?", noticeId);
        jdbc.update("UPDATE match_candidate SET item_id=? WHERE candidate_id=?", material, candidateId);

        long caseId = register();
        mvc.perform(get("/api/recalls/{id}", caseId).with(user(qa())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lots[0].lotId").value(selectedLotId))
                .andExpect(jsonPath("$.lots[0].selected").value(false));
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/recalls/{id}/lots", caseId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"lotIds\":[" + selectedLotId + "]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.targets[0].selected").value(true));
        mvc.perform(put("/api/recalls/{id}/lots", caseId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"lotIds\":[]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.targets[0].selected").value(false));
    }

    @Test
    void sharedProductFromTwoMaterialLots_countsStockAndNetDeliveriesOnce() throws Exception {
        int material = jdbc.queryForObject("""
                INSERT INTO item(item_code,item_type,name,unit) VALUES ('F05-M2','MATERIAL','test','KG') RETURNING item_id
                """, Integer.class);
        int site = jdbc.queryForObject("SELECT site_id FROM site WHERE site_code='F05-S'", Integer.class);
        for (int n = 1; n <= 2; n++) {
            long materialLot = jdbc.queryForObject("""
                    INSERT INTO lot(item_id,lot_no) VALUES (?,'F05-M2-' || ?) RETURNING lot_id
                    """, Long.class, material, n);
            jdbc.update("""
                    INSERT INTO lot_genealogy(product_lot_id,material_lot_id,production_no,site_id,qty_used)
                    VALUES (?,?, 'F05-PROD-2', ?, 2)
                    """, selectedLotId, materialLot, site);
        }
        jdbc.update("UPDATE match_candidate SET item_id=? WHERE candidate_id=?", material, candidateId);
        int otherSite = jdbc.queryForObject("""
                INSERT INTO site(site_code,site_type,name) VALUES ('F05-T','DC','test') RETURNING site_id
                """, Integer.class);
        jdbc.update("INSERT INTO inventory_balance(site_id,lot_id,qty) VALUES (?,?,3)", otherSite, selectedLotId);
        jdbc.update("""
                INSERT INTO inventory_txn(site_id,source_txn_id,txn_type,lot_id,qty_delta,
                    counterparty_type,counterparty_code,occurred_at,file_id,content_hash,ingested_at)
                VALUES (?,'F05-D2','DELIVERY',?,-7,'CUSTOMER','F05-C',TIMESTAMP '2026-12-14 11:00',1,repeat('b',64),TIMESTAMP '2026-12-14 11:00'),
                       (?,'F05-R','RETURN',?,5,'CUSTOMER','F05-C',TIMESTAMP '2026-12-14 12:00',1,repeat('c',64),TIMESTAMP '2026-12-14 12:00')
                """, site, selectedLotId, site, selectedLotId);
        long caseId = register();
        mvc.perform(get("/api/recalls/{id}", caseId).with(user(qa())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lots.length()").value(1))
                .andExpect(jsonPath("$.stock.length()").value(2))
                .andExpect(jsonPath("$.targets.length()").value(3))
                .andExpect(jsonPath("$.targets[0].shippedQty").value(12));
    }

    @Test
    void refreshTargets_updatesLateDeliveriesWithoutLosingConfirmedQtyOrBlockHistory() throws Exception {
        long caseId = register();
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk());
        long targetId = jdbc.queryForObject("""
                SELECT target_id FROM recall_case_target WHERE case_id=? AND target_type='CUSTOMER'
                """, Long.class, caseId);
        mvc.perform(patch("/api/recalls/{id}/targets/{targetId}", caseId, targetId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmedReturnedQty\":3}"))
                .andExpect(status().isOk());
        int site = jdbc.queryForObject("SELECT site_id FROM site WHERE site_code='F05-S'", Integer.class);
        jdbc.update("""
                INSERT INTO block_request(case_id,site_id,lot_id,status,requested_at,acked_at)
                VALUES (?,?,?,'ACKED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, caseId, site, selectedLotId);
        jdbc.update("INSERT INTO customer(customer_code,name) VALUES ('F05-C2','test')");
        int otherSite = jdbc.queryForObject("""
                INSERT INTO site(site_code,site_type,name) VALUES ('F05-T','DC','test') RETURNING site_id
                """, Integer.class);
        jdbc.update("INSERT INTO inventory_balance(site_id,lot_id,qty) VALUES (?,?,4)", otherSite, selectedLotId);
        jdbc.update("""
                INSERT INTO inventory_txn(site_id,source_txn_id,txn_type,lot_id,qty_delta,
                    counterparty_type,counterparty_code,occurred_at,file_id,content_hash,ingested_at)
                VALUES (?,'F05-D2','DELIVERY',?,-5,'CUSTOMER','F05-C',CURRENT_TIMESTAMP,1,repeat('b',64),CURRENT_TIMESTAMP),
                       (?,'F05-R','RETURN',?,2,'CUSTOMER','F05-C',CURRENT_TIMESTAMP,1,repeat('c',64),CURRENT_TIMESTAMP),
                       (?,'F05-D3','DELIVERY',?,-4,'CUSTOMER','F05-C2',CURRENT_TIMESTAMP,1,repeat('d',64),CURRENT_TIMESTAMP)
                """, site, selectedLotId, site, selectedLotId, otherSite, selectedLotId);
        String url = "/api/recalls/" + caseId + "/targets/refresh";
        mvc.perform(post(url).with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(url).with(user(qa())).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock.length()").value(2))
                .andExpect(jsonPath("$.targets.length()").value(4))
                .andExpect(jsonPath("$.targets[0].targetId").value(targetId))
                .andExpect(jsonPath("$.targets[0].shippedQty").value(13))
                .andExpect(jsonPath("$.targets[0].confirmedReturnedQty").value(3))
                .andExpect(jsonPath("$.targets[1].shippedQty").value(4))
                .andExpect(jsonPath("$.blockRequests[0].status").value("ACKED"));
        mvc.perform(post(url).with(user(qa())).with(csrf())).andExpect(status().isOk());
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM recall_case_target WHERE case_id=?", Integer.class, caseId)).isEqualTo(4);
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isOk());
        mvc.perform(post(url).with(user(qa())).with(csrf())).andExpect(status().isConflict());
    }

    @Test
    void refreshTargets_allowsRegisteredButRejectsCancelled() throws Exception {
        long caseId = register();
        String url = "/api/recalls/" + caseId + "/targets/refresh";
        mvc.perform(post(url).with(user(qa())).with(csrf())).andExpect(status().isOk());
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isOk());
        mvc.perform(post(url).with(user(qa())).with(csrf())).andExpect(status().isConflict());
    }

    @Test
    void failedAck_canBeRetriedWithSameRequest() throws Exception {
        long caseId = register();
        mvc.perform(patch("/api/recalls/{id}/status", caseId).with(user(qa())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk());
        String url = "/api/recalls/" + caseId + "/block-requests";
        mvc.perform(post(url).with(user(qa())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"siteCodes\":[\"F05-S\"]}")).andExpect(status().isOk());
        long requestId = jdbc.queryForObject("SELECT request_id FROM block_request WHERE case_id=?", Long.class, caseId);
        blocks.poll();
        Path ack = DATA_DIR.resolve("inbox/F05-S/ack/ACK_" + requestId + ".csv");
        Files.createDirectories(ack.getParent());
        Files.writeString(ack, "request_id,result,applied_at,message\n" + requestId + ",FAIL,2026-12-22T10:00:00,거부\n");
        blocks.poll();
        mvc.perform(post(url).with(user(qa())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"siteCodes\":[\"F05-S\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.blockRequests[0].status").value("REQUESTED"));
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM block_request WHERE case_id=?", Integer.class, caseId)).isEqualTo(1);
        blocks.poll();
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT status FROM block_request WHERE request_id=?", String.class, requestId)).isEqualTo("SENT");
    }

    private long register() throws Exception {
        mvc.perform(post("/api/recalls").with(user(qa())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body())).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT case_id FROM recall_case WHERE notice_id=?", Long.class, noticeId);
    }

    private String body() { return "{\"noticeId\":" + noticeId + ",\"candidateIds\":[" + candidateId + "]}"; }
    private LoginUser qa() { return new LoginUser(qaId, "f05-qa", "x", "test", Role.QUALITY_MANAGER, true); }
    private static Path temporaryDataDir() {
        try { return Files.createTempDirectory("safeoo-recall-test"); }
        catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }
}
