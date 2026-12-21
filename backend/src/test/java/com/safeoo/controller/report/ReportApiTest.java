package com.safeoo.controller.report;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.FileSystemUtils;

import com.safeoo.domain.auth.Role;
import com.safeoo.service.auth.LoginUser;

/**
 * 보고서 목록·다운로드 API (F09-02, §10.1 "PDF 다운로드 성공은 application/pdf와 Content-Disposition 파일명, 실패는 공통 JSON 오류").
 * 보고서 3건: 12-16 성공(파일 있음), 12-17 실패, 12-18 성공(파일 없음 = 지워짐).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReportApiTest {

    private static final byte[] PDF = "%PDF-1.7 test".getBytes();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Value("${safeoo.report.dir}")
    String reportDir;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.execute("TRUNCATE report RESTART IDENTITY");
        FileSystemUtils.deleteRecursively(Path.of(reportDir).toFile());
        Files.createDirectories(Path.of(reportDir, "2026"));
        Files.write(Path.of(reportDir, "2026", "20261216_risk_brief.pdf"), PDF);
        String insert = "INSERT INTO report (report_type, report_date, file_path, status, job_execution_id, created_at) "
                + "VALUES ('RISK_BRIEF', ?, ?, ?, ?, ?)";
        jdbc.update(insert, LocalDate.of(2026, 12, 16), "2026/20261216_risk_brief.pdf", "SUCCESS", 11,
                LocalDateTime.of(2026, 12, 16, 19, 31));
        jdbc.update(insert, LocalDate.of(2026, 12, 17), null, "FAILED", 12, LocalDateTime.of(2026, 12, 17, 19, 32));
        jdbc.update(insert, LocalDate.of(2026, 12, 18), "2026/20261218_risk_brief.pdf", "SUCCESS", 13,
                LocalDateTime.of(2026, 12, 18, 19, 33, 5));
    }

    @Test
    @DisplayName("목록은 보고서 일자 ↓이고, 생성 상태·다운로드 가능 여부·기준 시각을 준다")
    void reports_list() throws Exception {
        getAs(Role.QUALITY_MANAGER, get("/api/reports"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.content[*].reportDate", contains("2026-12-18", "2026-12-17", "2026-12-16")))
                .andExpect(jsonPath("$.content[*].status", contains("SUCCESS", "FAILED", "SUCCESS")))
                .andExpect(jsonPath("$.content[*].downloadable", contains(true, false, true)))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-12-18T19:33:05+09:00"))
                .andExpect(jsonPath("$.dataAsOf").value("2026-12-18T19:33:05+09:00"));
    }

    @Test
    @DisplayName("기간은 보고서 일자 양 끝 포함, 잘못된 기간·페이지는 400")
    void reports_filter() throws Exception {
        getAs(Role.ADMIN, get("/api/reports").param("from", "2026-12-16").param("to", "2026-12-17"))
                .andExpect(jsonPath("$.content[*].reportDate", contains("2026-12-17", "2026-12-16")));
        getAs(Role.ADMIN, get("/api/reports").param("from", "2026-12-18").param("to", "2026-12-16"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("to"));
        getAs(Role.ADMIN, get("/api/reports").param("from", "12/16"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("from"));
        getAs(Role.ADMIN, get("/api/reports").param("size", "0"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("다운로드: application/pdf와 파일 이름을 돌려준다")
    void download_pdf() throws Exception {
        getAs(Role.QUALITY_MANAGER, get("/api/reports/" + id("2026-12-16") + "/file"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition", containsString("20261216_risk_brief.pdf")))
                .andExpect(content().bytes(PDF));
    }

    @Test
    @DisplayName("생성에 실패한 보고서는 409 INVALID_STATE, 파일이 없으면 404, 없는 보고서도 404")
    void download_errors() throws Exception {
        getAs(Role.ADMIN, get("/api/reports/" + id("2026-12-17") + "/file"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        getAs(Role.ADMIN, get("/api/reports/" + id("2026-12-18") + "/file"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        getAs(Role.ADMIN, get("/api/reports/999999/file"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("보고서 폴더 밖을 가리키는 경로는 내려주지 않는다")
    void download_pathOutsideReportDir_notFound() throws Exception {
        jdbc.update("UPDATE report SET file_path = '../../build.gradle' WHERE report_date = ?", LocalDate.of(2026, 12, 18));

        getAs(Role.QUALITY_MANAGER, get("/api/reports/" + id("2026-12-18") + "/file"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("재고관리 담당자는 보고서 목록·파일에 접근할 수 없다(403)")
    void inventoryManager_forbidden() throws Exception {
        getAs(Role.INVENTORY_MANAGER, get("/api/reports")).andExpect(status().isForbidden());
        getAs(Role.INVENTORY_MANAGER, get("/api/reports/" + id("2026-12-16") + "/file")).andExpect(status().isForbidden());
    }

    private long id(String date) {
        return jdbc.queryForObject("SELECT report_id FROM report WHERE report_date = ?::date", Long.class, date);
    }

    private ResultActions getAs(Role role, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(user(new LoginUser(1, "u", "x", "사용자", role, true))));
    }
}
