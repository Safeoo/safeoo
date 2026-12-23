package com.safeoo.dao;

import java.time.LocalDateTime;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** {@code match_candidate}: 공고별 품목 후보 (PROJECT_SPEC §7.4). 후보는 PENDING으로만 넣는다. */
@Mapper
public interface MatchCandidateDao {

    /**
     * 같은 (공고, 품목) 후보가 이미 있으면 넣지 않는다. 재실행·재시작해도 후보가 늘지 않고, 사람이 검토한 상태도 그대로 둔다.
     *
     * @return 새로 넣은 행 수(0 또는 1)
     */
    int insertIfAbsent(@Param("noticeId") long noticeId, @Param("itemId") long itemId,
                       @Param("method") String method, @Param("evidence") String evidence);

    /** AI 후보. confidence를 함께 넣는다. 이미 있는 (공고, 품목) 후보는 그대로 둔다 */
    int insertAiIfAbsent(@Param("noticeId") long noticeId, @Param("itemId") long itemId,
                         @Param("confidence") java.math.BigDecimal confidence, @Param("evidence") String evidence);

    /**
     * 공고 내용이 바뀌었을 때 이전 내용으로 기계가 만든 미검토 후보(규칙·AI, {@code PENDING})를 지운다.
     * 다시 매칭한 결과만 최신 공고 기준의 후보로 남게 하기 위해서다. 사람이 검토한 후보({@code ACCEPTED}·{@code REJECTED})와
     * 사람이 직접 추가한 후보({@code MANUAL})는 이력으로 남긴다.
     *
     * @return 지운 후보 수
     */
    int deleteStaleMachineCandidates(@Param("noticeId") long noticeId);

    /** 검토 전에 현재 상태를 잠그고 읽는다. 두 사람이 같은 후보를 동시에 검토하면 뒤 사람은 바뀐 상태를 본다(409) */
    Optional<String> findStatusForUpdate(@Param("candidateId") long candidateId);

    int updateReview(@Param("candidateId") long candidateId, @Param("status") String status,
                     @Param("reviewedBy") Integer reviewedBy, @Param("reviewedAt") LocalDateTime reviewedAt,
                     @Param("comment") String comment);

    /**
     * 담당자가 수동 검색으로 고른 품목을 후보로 넣는다(F06-05, {@code MANUAL}, {@code PENDING}).
     *
     * @return 새 후보 ID. 같은 (공고, 품목) 후보가 이미 있으면 빈 값
     */
    Optional<Long> insertManual(@Param("noticeId") long noticeId, @Param("itemId") long itemId,
                                @Param("evidence") String evidence);
}
