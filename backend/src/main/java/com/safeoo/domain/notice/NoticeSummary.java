package com.safeoo.domain.notice;

/**
 * 공고 AI 요약 (F06-01, PROJECT_SPEC §10.4 AI-SUM). 스키마 검증을 통과한 값만 담는다.
 * {@code mfgDate}·{@code expiry}는 원문 문자열이다. LOT 선택에는 {@link RecallNotice}의 날짜 범위를 쓴다.
 */
public record NoticeSummary(
        String summary,
        HazardType hazardType,
        String productName,
        String manufacturer,
        String mfgDate,
        String expiry,
        Severity severityHint) {

    public enum HazardType {
        MICROBIAL("미생물"),
        FOREIGN_MATTER("이물"),
        CHEMICAL("화학"),
        LABELING("표시기준"),
        LICENSE_VIOLATION("영업·신고 위반"),
        OTHER("기타");

        private final String label;

        HazardType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static HazardType fromLabel(String label) {
            for (HazardType t : values()) {
                if (t.label.equals(label)) {
                    return t;
                }
            }
            throw new IllegalArgumentException("알 수 없는 위해 유형: " + label);
        }
    }

    public enum Severity {
        HIGH("높음"),
        MEDIUM("중간"),
        LOW("낮음");

        private final String label;

        Severity(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static Severity fromLabel(String label) {
            for (Severity s : values()) {
                if (s.label.equals(label)) {
                    return s;
                }
            }
            throw new IllegalArgumentException("알 수 없는 심각도: " + label);
        }
    }
}
