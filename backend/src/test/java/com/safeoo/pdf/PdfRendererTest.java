package com.safeoo.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.safeoo.dao.RiskBriefDao.AcceptedImpact;
import com.safeoo.dao.RiskBriefDao.BriefNotice;
import com.safeoo.service.inventory.FreshnessService.SiteFreshness;
import com.safeoo.service.report.RiskBrief;

/**
 * 위험 브리핑 PDF (F09-01 인수 조건 "한글 깨짐 없음", "AI 실패 공고는 '요약 실패-원문 참조' 표기", §10.5).
 * PDF에서 글자를 다시 뽑아 한글이 그대로 나오는지, 글꼴이 NanumGothic으로 들어갔는지 본다. Spring·DB 없이 돈다.
 */
class PdfRendererTest {

    private static final PdfRenderer RENDERER = new PdfRenderer();
    private static String text;
    private static List<String> fonts;
    private static int pages;

    @BeforeAll
    static void render() throws IOException {
        byte[] pdf = RENDERER.render(RiskBriefHtml.render(brief()));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            text = new PDFTextStripper().getText(doc);
            pages = doc.getNumberOfPages();
            fonts = new ArrayList<>();
            for (PDPage page : doc.getPages()) {
                for (var name : page.getResources().getFontNames()) {
                    PDFont font = page.getResources().getFont(name);
                    fonts.add(font.getName());
                }
            }
        }
    }

    @Test
    @DisplayName("한글 제목·요약·공고 원문이 깨지지 않고 PDF 글자로 나온다")
    void korean_textExtractable() {
        // 쪽 바닥글(@page 여백 상자)까지 한글이 나와야 한다
        assertThat(text).contains("Safeoo 일일 위험 브리핑 · 1 / 1", "2026-12-16", "양념 돼지갈비", "대장균 기준 초과로 회수한다.",
                "수집 요약", "데이터 최신성", "가상 데이터(시연용)");
        assertThat(fonts).isNotEmpty().allMatch(name -> name.contains("NanumGothic"));
    }

    @Test
    @DisplayName("요약에 실패한 공고는 '요약 실패-원문 참조'와 회수 사유 원문을 싣는다")
    void failedSummary_marked() {
        assertThat(text).contains("요약 실패-원문 참조", "이물(금속) 혼입");
    }

    @Test
    @DisplayName("공고 원문의 <·& 같은 문자는 HTML로 해석되지 않고 글자 그대로 나온다")
    void html_escaped() {
        assertThat(text).contains("<특가> 만두 & 교자");
    }

    @Test
    @DisplayName("수집 요약은 신규·변경·요약 실패 건수를, 채택 후보는 재고·납품 영향을 싣는다")
    void summaryAndImpact() {
        // 신규 1(돼지갈비), 변경 2(만두, 요거트), 요약 실패 1(만두)
        String flat = text.replaceAll("\\s+", " ");
        assertThat(flat).contains("신규 공고 1", "변경 공고 2", "요약 실패 1");
        assertThat(flat).contains("P-001", "1,234.5 EA", "지연");
        assertThat(pages).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("공고가 없는 날도 빈 보고서를 만든다")
    void emptyDay() throws IOException {
        RiskBrief empty = new RiskBrief(LocalDate.of(2026, 12, 17), LocalDateTime.of(2026, 12, 17, 19, 31),
                List.of(), 0, List.of(), List.of(), false);

        try (PDDocument doc = Loader.loadPDF(RENDERER.render(RiskBriefHtml.render(empty)))) {
            String t = new PDFTextStripper().getText(doc);
            assertThat(t).contains("수집·변경된 공고가 없습니다.", "AI 기능이 꺼져 있어");
        }
    }

    private static RiskBrief brief() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 16, 19, 30);
        List<BriefNotice> notices = List.of(
                new BriefNotice(1, "3000238597", "양념 돼지갈비", "업체A", "1등급", "대장균 기준 초과", at, true,
                        "RULE_MATCHED", "SUCCESS", "대장균 기준 초과로 회수한다.", "미생물", "높음", 1, 1, 0),
                new BriefNotice(2, "3000238270", "<특가> 만두 & 교자", "업체B", "2등급", "이물(금속) 혼입",
                        at.minusDays(3), false, "AI_FAILED", "AI_FAILED", null, null, null, 0, 0, 0),
                new BriefNotice(3, "3000238196", "요거트", "업체C", null, "세균수 초과", at.minusDays(5), false,
                        "NO_MATCH", "SUCCESS", "세균수 초과로 회수한다.", "미생물", "낮음", 0, 0, 0));
        List<AcceptedImpact> impacts = List.of(new AcceptedImpact(10, "3000238597", "양념 돼지갈비", "P-001",
                "양념 돼지갈비 1kg", "PRODUCT", "EA", true, 3, 2, new BigDecimal("1234.5"), 4, 2,
                new BigDecimal("300"), 0));
        List<SiteFreshness> sites = List.of(new SiteFreshness("F01", "평택공장", 60,
                OffsetDateTime.parse("2026-12-16T17:00:00+09:00"), OffsetDateTime.parse("2026-12-16T16:58:00+09:00"),
                12, null, "STALE"));
        return new RiskBrief(LocalDate.of(2026, 12, 16), at.plusMinutes(1), notices, 2, impacts, sites, true);
    }
}
