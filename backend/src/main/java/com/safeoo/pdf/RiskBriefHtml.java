package com.safeoo.pdf;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import org.jsoup.nodes.Entities;

import com.safeoo.dao.RiskBriefDao.AcceptedImpact;
import com.safeoo.dao.RiskBriefDao.BriefNotice;
import com.safeoo.service.inventory.FreshnessService.SiteFreshness;
import com.safeoo.service.report.RiskBrief;

/**
 * 일일 위험 브리핑 HTML (PROJECT_SPEC §10.5 "HTML(문자열 템플릿)"). 값은 모두 HTML 이스케이프한다(공고 원문에 &lt;·&amp;가 온다).
 * 글꼴은 {@link PdfRenderer}가 넣는 NanumGothic이다.
 *
 * <p>순서(F09-01): 수집 요약 → 신규·변경 공고(AI 요약, 실패면 "요약 실패-원문 참조") → 후보 검토 상태 → 채택 후보 영향 → 데이터 최신성.
 */
public final class RiskBriefHtml {

    public static final String SUMMARY_FAILED = "요약 실패-원문 참조";
    public static final String VIRTUAL_DATA = "가상 데이터(시연용)";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Map<String, String> MATCH_STATUS = Map.of(
            "UNPROCESSED", "미처리", "RULE_MATCHED", "규칙 일치", "AI_CANDIDATES", "AI 후보",
            "NO_MATCH", "일치 없음", "AI_FAILED", "AI 실패", "MANUAL_REQUIRED", "수동 확인 필요");
    private static final Map<String, String> FEED_STATUS = Map.of(
            "FRESH", "정상", "STALE", "지연", "NO_DATA", "미수신");
    private static final Map<String, String> ITEM_TYPE = Map.of("PRODUCT", "완제품", "MATERIAL", "원재료");

    private static final String STYLE = """
            /* 쪽 바닥글(@bottom-center)은 body 글꼴을 물려받지 않아 따로 지정한다. 없으면 기본 글꼴로 한글이 깨진다 */
            @page { size: A4; margin: 16mm 14mm; @bottom-center { content: "Safeoo 일일 위험 브리핑 · " counter(page) " / " counter(pages); font-family: 'NanumGothic'; font-size: 8pt; color: #666; } }
            body { font-family: 'NanumGothic'; font-size: 9.5pt; color: #1f2328; line-height: 1.45; }
            h1 { font-size: 17pt; margin: 0 0 2mm; }
            h2 { font-size: 12pt; margin: 6mm 0 2mm; padding-bottom: 1mm; border-bottom: 1px solid #ccd3da; }
            .muted { color: #656d76; }
            .note { font-size: 8.5pt; color: #794700; background: #fff4df; padding: 1.5mm 2mm; }
            table { width: 100%; border-collapse: collapse; margin-top: 1mm; }
            th, td { border: 1px solid #d8dde3; padding: 1.2mm 1.6mm; text-align: left; vertical-align: top; }
            th { background: #f0f3f7; font-weight: bold; }
            td.num, th.num { text-align: right; }
            .fail { color: #962234; font-weight: bold; }
            .tag { font-size: 8pt; color: #656d76; }
            .kpi td { border: none; padding: 0 4mm 0 0; }
            .kpi strong { font-size: 14pt; }
            """;

    private RiskBriefHtml() {
    }

    public static String render(RiskBrief b) {
        StringBuilder h = new StringBuilder(16_384);
        h.append("<!DOCTYPE html><html lang=\"ko\"><head><meta charset=\"UTF-8\"/><title>일일 위험 브리핑 ")
                .append(b.reportDate()).append("</title><style>").append(STYLE).append("</style></head><body>");
        h.append("<h1>일일 위험 브리핑 · ").append(b.reportDate()).append("</h1>");
        h.append("<p class=\"muted\">생성 ").append(TIME.format(b.generatedAt()))
                .append(" (KST) · 대상: ").append(b.reportDate())
                .append(" 00:00부터 생성 시각까지 처음 수집했거나 내용이 바뀐 식약처 회수·판매중지 공고</p>");
        h.append("<p class=\"note\">자사 품목·LOT·재고·납품 수치는 ").append(VIRTUAL_DATA)
                .append("이며 실제 업체의 거래 사실이 아닙니다. AI 요약·후보는 담당자 검토 전 참고 정보입니다.</p>");

        collectionSummary(h, b);
        notices(h, b);
        impacts(h, b);
        freshness(h, b);
        h.append("</body></html>");
        return h.toString();
    }

    private static void collectionSummary(StringBuilder h, RiskBrief b) {
        h.append("<h2>1. 수집 요약</h2><table class=\"kpi\"><tr>")
                .append(kpi("신규 공고", b.newCount()))
                .append(kpi("변경 공고", b.changedCount()))
                .append(kpi("요약 실패", b.summaryFailedCount()))
                .append(kpi("대상 공고의 검토 대기 후보", b.pendingCandidates()))
                .append(kpi("검토 대기 공고(전체)", b.pendingReviewNotices()))
                .append("</tr></table>");
        if (!b.aiEnabled()) {
            h.append("<p class=\"muted\">AI 기능이 꺼져 있어 요약·AI 후보 없이 원문과 규칙·수동 후보로 판단합니다.</p>");
        }
    }

    private static void notices(StringBuilder h, RiskBrief b) {
        h.append("<h2>2. 신규·변경 공고와 후보 검토 상태</h2>");
        if (b.notices().isEmpty()) {
            h.append("<p class=\"muted\">수집·변경된 공고가 없습니다.</p>");
            return;
        }
        h.append("<table><thead><tr><th style=\"width:22%\">제품 · 업체</th><th style=\"width:8%\">등급</th>")
                .append("<th>AI 요약</th><th style=\"width:11%\">매칭</th>")
                .append("<th class=\"num\" style=\"width:13%\">후보 대기/채택/기각</th></tr></thead><tbody>");
        for (BriefNotice n : b.notices()) {
            h.append("<tr><td>").append(esc(orDash(n.productName()))).append("<br/><span class=\"tag\">")
                    .append(esc(orDash(n.businessName()))).append(" · ").append(n.isNew() ? "신규" : "변경")
                    .append(" · ").append(esc(n.rtrvldsuseSeq())).append("</span></td>")
                    .append("<td>").append(esc(orDash(n.gradeName()))).append("</td><td>");
            if (n.summary() != null) {
                h.append(esc(n.summary())).append("<br/><span class=\"tag\">").append(esc(orDash(n.hazardType())))
                        .append(" · 심각도 ").append(esc(orDash(n.severityHint()))).append("</span>");
            } else if (n.aiStatus() != null) {
                h.append("<span class=\"fail\">").append(SUMMARY_FAILED).append("</span><br/>")
                        .append("<span class=\"tag\">회수 사유: ").append(esc(orDash(n.reason()))).append("</span>");
            } else {
                h.append("<span class=\"tag\">요약 없음 · 회수 사유: ").append(esc(orDash(n.reason()))).append("</span>");
            }
            h.append("</td><td>").append(esc(MATCH_STATUS.getOrDefault(n.matchStatus(), orDash(n.matchStatus()))))
                    .append("</td><td class=\"num\">").append(n.pendingCount()).append(" / ")
                    .append(n.acceptedCount()).append(" / ").append(n.rejectedCount()).append("</td></tr>");
        }
        h.append("</tbody></table>");
    }

    private static void impacts(StringBuilder h, RiskBrief b) {
        h.append("<h2>3. 채택 후보의 영향 범위</h2>");
        if (b.impacts().isEmpty()) {
            h.append("<p class=\"muted\">대상 공고에 채택된 후보가 없습니다.</p>");
            return;
        }
        h.append("<p class=\"muted\">지금 시점 사내 데이터 기준, 품목의 전체 LOT입니다. 공고의 제조일·소비기한으로 대상 LOT을 좁히는 것은 회수 건에서 합니다. (")
                .append(VIRTUAL_DATA).append(")</p>");
        h.append("<table><thead><tr><th>공고</th><th>자사 품목</th><th class=\"num\">재고 LOT(사업장)</th>")
                .append("<th class=\"num\">재고 수량</th><th class=\"num\">납품 건수(납품처)</th><th class=\"num\">납품 수량</th>")
                .append("<th class=\"num\">사용된 완제품 LOT</th></tr></thead><tbody>");
        for (AcceptedImpact i : b.impacts()) {
            h.append("<tr><td>").append(esc(orDash(i.noticeProductName()))).append("<br/><span class=\"tag\">")
                    .append(esc(i.rtrvldsuseSeq())).append("</span></td><td>").append(esc(i.itemCode())).append(' ')
                    .append(esc(i.itemName())).append("<br/><span class=\"tag\">")
                    .append(esc(ITEM_TYPE.getOrDefault(i.itemType(), i.itemType())))
                    .append(i.virtualItem() ? " · " + VIRTUAL_DATA : "").append("</span></td>")
                    .append("<td class=\"num\">").append(i.stockLots()).append(" (").append(i.stockSites()).append(")</td>")
                    .append("<td class=\"num\">").append(qty(i.stockQty())).append(' ').append(esc(orDash(i.unit()))).append("</td>")
                    .append("<td class=\"num\">").append(i.deliveries()).append(" (").append(i.customers()).append(")</td>")
                    .append("<td class=\"num\">").append(qty(i.deliveredQty())).append(' ').append(esc(orDash(i.unit()))).append("</td>")
                    .append("<td class=\"num\">").append("MATERIAL".equals(i.itemType()) ? String.valueOf(i.productLots()) : "—")
                    .append("</td></tr>");
        }
        h.append("</tbody></table>");
    }

    private static void freshness(StringBuilder h, RiskBrief b) {
        h.append("<h2>4. 데이터 최신성</h2>");
        if (b.sites().isEmpty()) {
            h.append("<p class=\"muted\">등록된 사업장이 없습니다.</p>");
            return;
        }
        h.append("<table><thead><tr><th>사업장</th><th>상태</th><th>마지막 파일 수신</th><th>마지막 거래</th>")
                .append("<th>순번 누락</th></tr></thead><tbody>");
        for (SiteFreshness s : b.sites()) {
            boolean bad = !"FRESH".equals(s.status()) || (s.missingSeq() != null && !s.missingSeq().isBlank());
            h.append("<tr><td>").append(esc(s.siteCode())).append(' ').append(esc(orDash(s.siteName())))
                    .append("</td><td").append(bad ? " class=\"fail\"" : "").append(">")
                    .append(esc(FEED_STATUS.getOrDefault(s.status(), orDash(s.status())))).append("</td><td>")
                    .append(time(s.lastFileAt())).append("</td><td>").append(time(s.lastTxnAt())).append("</td><td>")
                    .append(esc(orDash(s.missingSeq()))).append("</td></tr>");
        }
        h.append("</tbody></table>");
    }

    private static String kpi(String label, long value) {
        return "<td><span class=\"muted\">" + label + "</span><br/><strong>" + value + "</strong></td>";
    }

    private static String qty(BigDecimal value) {
        return value == null ? "0" : new DecimalFormat("#,##0.###").format(value);
    }

    private static String time(OffsetDateTime t) {
        return t == null ? "—" : TIME.format(t.toLocalDateTime());
    }

    private static String orDash(String s) {
        return s == null || s.isBlank() ? "—" : s;
    }

    private static String esc(String s) {
        return s == null ? "" : Entities.escape(s);
    }
}
