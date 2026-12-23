package com.safeoo.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.safeoo.ai.MatchResult.AiCandidate;

/**
 * AI 후보 신뢰도 상한. 모델이 이름만 비슷한 품목에 높은 신뢰도를 붙이는 것을 서버에서 막는다.
 *
 * <p>자사 완제품은 자사가 만든 것이라, 다른 회사의 공고 제품과 이름이 같아도 같은 제품일 가능성은 낮다.
 * 공고 제품이 자사와 이어지는 경로는 "공고 제조업체에게서 원재료를 샀다"뿐이므로 그것을 Tool 결과로 확인한 정도로 상한을 둔다.
 * <ul>
 *   <li>매입 이력({@code getPurchaseHistory})의 공급사가 공고 제조업체와 같다: 상한 없음</li>
 *   <li>품목 공급사가 공고 제조업체와 같다(매입 이력으로는 확인 안 됨): {@value #SUPPLIER_CAP_TEXT}</li>
 *   <li>그 밖(이름만 비슷함, 제조업체 정보 없음): {@value #NAME_ONLY_CAP_TEXT}</li>
 * </ul>
 * 낮춘 후보는 근거 끝에 이유를 붙이고, 조정한 신뢰도가 높은 순서로 다시 줄 세운다. 원래 응답은 {@code ai_call_log}에 그대로 남는다.
 */
final class ConfidenceCap {

    static final String SUPPLIER_CAP_TEXT = "0.7";
    static final String NAME_ONLY_CAP_TEXT = "0.3";
    static final BigDecimal SUPPLIER_CAP = new BigDecimal(SUPPLIER_CAP_TEXT);
    static final BigDecimal NAME_ONLY_CAP = new BigDecimal(NAME_ONLY_CAP_TEXT);

    /** 회사 이름 비교에서 빼는 법인 표기 */
    private static final Pattern LEGAL_FORM =
            Pattern.compile("주식회사|유한회사|합자회사|농업회사법인|영농조합법인|\\(주\\)|\\(유\\)|\\(합\\)|㈜");
    private static final Pattern NOT_NAME = Pattern.compile("[^\\p{L}\\p{N}]");
    /** 정규화한 이름이 이보다 짧으면 비교하지 않는다(한 글자 포함 관계로 같은 회사가 되지 않게) */
    private static final int MIN_NAME_LENGTH = 2;

    private ConfidenceCap() {
    }

    /**
     * @param manufacturer 공고 제조업체(BSSHNM)
     * @param suppliers 품목 코드 → 품목 공급사 이름(검색 Tool 결과, 완제품은 null)
     * @param purchaseSuppliers 품목 코드 → 매입 이력의 공급사 이름(매입 이력 Tool 결과)
     */
    static List<AiCandidate> apply(List<AiCandidate> candidates, String manufacturer, Map<String, String> suppliers,
                                   Map<String, Set<String>> purchaseSuppliers) {
        List<AiCandidate> result = new ArrayList<>(candidates.size());
        for (AiCandidate c : candidates) {
            result.add(cap(c, manufacturer, suppliers.get(c.itemCode()),
                    purchaseSuppliers.getOrDefault(c.itemCode(), Set.of())));
        }
        // List.sort는 안정 정렬이라 같은 신뢰도면 모델이 준 순서를 지킨다
        result.sort(Comparator.comparing(AiCandidate::confidence).reversed());
        return List.copyOf(result);
    }

    private static AiCandidate cap(AiCandidate c, String manufacturer, String supplier, Set<String> purchasedFrom) {
        if (purchasedFrom.stream().anyMatch(name -> sameCompany(manufacturer, name))) {
            return c;
        }
        boolean supplierMatches = sameCompany(manufacturer, supplier);
        BigDecimal cap = supplierMatches ? SUPPLIER_CAP : NAME_ONLY_CAP;
        if (c.confidence().compareTo(cap) <= 0) {
            return c;
        }
        String reason = supplierMatches
                ? "품목 공급사는 공고 제조업체와 같지만 그 업체의 매입 이력은 확인되지 않았다"
                : isBlank(manufacturer)
                        ? "공고에 제조업체가 없어 공급사·매입처를 확인할 수 없다"
                        : "공고 제조업체 '" + manufacturer.trim() + "'이(가) 이 품목의 공급사·매입처로 확인되지 않아 이름 유사로만 본다";
        String evidence = c.evidence() + " [서버 조정: 신뢰도 " + twoDigits(c.confidence()) + " → " + twoDigits(cap)
                + ". " + reason + "]";
        return new AiCandidate(c.itemCode(), cap, evidence);
    }

    /** 법인 표기·띄어쓰기·기호를 빼고 한쪽이 다른 쪽을 포함하면 같은 회사로 본다 */
    static boolean sameCompany(String a, String b) {
        String x = normalize(a);
        String y = normalize(b);
        if (x.length() < MIN_NAME_LENGTH || y.length() < MIN_NAME_LENGTH) {
            return false;
        }
        return x.contains(y) || y.contains(x);
    }

    private static String normalize(String name) {
        if (name == null) {
            return "";
        }
        String withoutForm = LEGAL_FORM.matcher(name).replaceAll("");
        return NOT_NAME.matcher(withoutForm).replaceAll("").toLowerCase(Locale.ROOT);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String twoDigits(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
