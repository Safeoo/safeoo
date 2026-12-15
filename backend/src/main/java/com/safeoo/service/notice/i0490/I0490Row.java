package com.safeoo.service.notice.i0490;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * I0490 응답의 공고 1행. 외부 필드명을 그대로 둔다(PROJECT_SPEC §8.5, CONVENTIONS §2.4).
 * 이 클래스는 {@link I0490NoticeMapper} 밖에서 쓰지 않는다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record I0490Row(
        @JsonProperty("RTRVLDSUSE_SEQ") String rtrvldsuseSeq,
        @JsonProperty("PRDTNM") String prdtnm,
        @JsonProperty("RTRVLPRVNS") String rtrvlprvns,
        @JsonProperty("BSSHNM") String bsshnm,
        @JsonProperty("ADDR") String addr,
        @JsonProperty("TELNO") String telno,
        @JsonProperty("BRCDNO") String brcdno,
        @JsonProperty("FRMLCUNIT") String frmlcunit,
        @JsonProperty("MNFDT") String mnfdt,
        @JsonProperty("RTRVLPLANDOC_RTRVLMTHD") String rtrvlplandocRtrvlmthd,
        @JsonProperty("DISTBTMLMT") String distbtmlmt,
        @JsonProperty("PRDLST_TYPE") String prdlstType,
        @JsonProperty("IMG_FILE_PATH") String imgFilePath,
        @JsonProperty("PRDLST_CD") String prdlstCd,
        @JsonProperty("CRET_DTM") String cretDtm,
        @JsonProperty("PRDLST_REPORT_NO") String prdlstReportNo,
        @JsonProperty("RTRVL_GRDCD_NM") String rtrvlGrdcdNm,
        @JsonProperty("PRDLST_CD_NM") String prdlstCdNm,
        @JsonProperty("LCNS_NO") String lcnsNo) {
}
