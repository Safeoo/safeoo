package com.safeoo.dao;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.safeoo.domain.notice.RecallNotice;

/** {@code recall_notice}: 회수 공고와 매칭·AI 요약 상태 (PROJECT_SPEC §7.4, F05-01, F06-01). */
@Mapper
public interface RecallNoticeDao {

    record NoticeUpsert(String rtrvldsuseSeq, String prdtnm, String rtrvlprvns, String bsshnm, String brcdno,
                        String prdlstReportNo, String mnfdt, String distbtmlmt, String prdlstType,
                        String rtrvlGrdcdNm, LocalDateTime cretDtm, String rawJson, String contentHash) {

        public static NoticeUpsert of(RecallNotice n, String rawJson) {
            return new NoticeUpsert(n.rtrvldsuseSeq(), n.productName(), n.reason(), n.businessName(), n.barcodeText(),
                    n.reportNo(), n.mfgDateText(), n.expiryDateText(), n.productType(), n.gradeName(), n.createdAt(),
                    rawJson, n.contentHash());
        }
    }

    /** @param inserted true면 새 공고, false면 내용이 바뀐 기존 공고 */
    record UpsertedNotice(long noticeId, boolean inserted) {
    }

    record StoredNotice(long noticeId, String rawJson) {
    }

    /** @param summary AI 요약문({@code ai_summary.summary}). 없으면 null */
    record MatchTarget(long noticeId, String rawJson, String summary) {
    }

    /**
     * 자연키({@code rtrvldsuse_seq})로 넣거나 갱신한다. 내용 해시가 같으면 아무것도 바꾸지 않고 빈 값을 돌려준다(F05-01).
     * 내용이 바뀌면 매칭·요약 상태를 처음으로 되돌려 다시 처리하게 한다.
     */
    Optional<UpsertedNotice> upsert(NoticeUpsert notice);

    List<StoredNotice> findByMatchStatus(String matchStatus);

    Optional<StoredNotice> findById(long noticeId);

    int updateMatchStatus(@Param("noticeId") long noticeId, @Param("matchStatus") String matchStatus);

    /** 요약 대상: 아직 요약하지 않았거나 {@code AI_FAILED}인 공고. {@code MANUAL_REQUIRED}는 빠진다(RC-23) */
    List<Long> findIdsForAiSummary();

    /** AI 후보 매칭 대상: 규칙 매칭이 안 됐거나({@code UNPROCESSED}) 지난번 AI 매칭이 실패한 공고 */
    List<Long> findIdsForAiMatch();

    Optional<MatchTarget> findMatchTargetById(long noticeId);

    int markSummarySuccess(@Param("noticeId") long noticeId, @Param("summaryJson") String summaryJson);

    /**
     * 실패 횟수를 올리고 {@code maxAttempts}번째 실패면 {@code MANUAL_REQUIRED}, 아니면 {@code AI_FAILED}로 바꾼다.
     *
     * @return 바뀐 {@code ai_status}
     */
    String markSummaryFailed(@Param("noticeId") long noticeId, @Param("maxAttempts") int maxAttempts);
}
